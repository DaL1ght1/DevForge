package com.example.devforge.service.implementation;

import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.ProvisionerTemplateClient.FetchedTemplate;
import com.example.devforge.client.TemplateValidationReport.Issue;
import com.example.devforge.dto.TemplateImportJobResponse;
import com.example.devforge.dto.TemplateImportRequest;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.GithubInstallationStatus;
import com.example.devforge.entity.TemplateImportJob;
import com.example.devforge.entity.TemplateImportStatus;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.PreviewUnavailableException;
import com.example.devforge.exception.ResourceNotFoundException;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.exception.UserNotFoundException;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.TemplateImportJobRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.TemplateImportJobService;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.TemplateImportService.ImportResult;
import com.example.devforge.service.TemplateImportService.Source;
import com.example.devforge.service.WorkspaceService;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Imports run on virtual threads after the request commits, at most {@link #MAX_RUNNING} per
 * instance and one open import per workspace. A job left open by a crashed instance is failed by
 * the sweeper so the workspace can start again.
 */
@Slf4j
@Service
public class TemplateImportJobServiceImplementation implements TemplateImportJobService {

  static final int MAX_RUNNING = 4;
  static final Duration STALE_AFTER = Duration.ofMinutes(10);
  private static final List<TemplateImportStatus> OPEN =
      List.of(TemplateImportStatus.PENDING, TemplateImportStatus.RUNNING);

  private final WorkspaceService workspaces;
  private final UserRepository users;
  private final GithubInstallationRepository installations;
  private final TemplateImportJobRepository jobs;
  private final ProvisionerTemplateClient provisioner;
  private final TemplateImportService imports;
  private final TransactionTemplate transactions;
  private final JsonMapper json;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  private final Semaphore running = new Semaphore(MAX_RUNNING);

  public TemplateImportJobServiceImplementation(
      WorkspaceService workspaces,
      UserRepository users,
      GithubInstallationRepository installations,
      TemplateImportJobRepository jobs,
      ProvisionerTemplateClient provisioner,
      TemplateImportService imports,
      TransactionTemplate transactions,
      JsonMapper json) {
    this.workspaces = workspaces;
    this.users = users;
    this.installations = installations;
    this.jobs = jobs;
    this.provisioner = provisioner;
    this.imports = imports;
    this.transactions = transactions;
    this.json = json;
  }

  @Override
  @Transactional
  public TemplateImportJobResponse start(
      UUID workspaceId, UUID keycloakId, TemplateImportRequest request) {
    Workspace workspace =
        workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN).getWorkspace();
    User user =
        users
            .findByKeycloakId(keycloakId)
            .orElseThrow(() -> new UserNotFoundException("User not found: " + keycloakId));
    GithubInstallation installation =
        installations
            .findFirstByWorkspaceIdAndStatusOrderByCreatedAtAsc(
                workspaceId, GithubInstallationStatus.ACTIVE)
            .orElseThrow(
                () -> new ConflictException("Connect GitHub to this workspace before importing"));
    if (jobs.existsByWorkspaceIdAndStatusIn(workspaceId, OPEN)) {
      throw new ConflictException("An import is already running in this workspace");
    }
    TemplateImportJob job =
        jobs.save(
            TemplateImportJob.builder()
                .workspace(workspace)
                .requestedBy(user)
                .installationId(installation.getInstallationId())
                .repository(request.repository())
                .ref(blankToNull(request.ref()))
                .path(blankToNull(request.path()))
                .build());
    UUID id = job.getId();
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            executor.execute(() -> run(id));
          }
        });
    return toResponse(job);
  }

  @Override
  @Transactional(readOnly = true)
  public TemplateImportJobResponse get(UUID workspaceId, UUID jobId, UUID keycloakId) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
    return jobs.findByIdAndWorkspaceId(jobId, workspaceId)
        .map(this::toResponse)
        .orElseThrow(() -> new ResourceNotFoundException("Import not found"));
  }

  @Override
  @Transactional(readOnly = true)
  public List<TemplateImportJobResponse> recent(UUID workspaceId, UUID keycloakId) {
    workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN);
    return jobs.findTop10ByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
        .map(this::toResponse)
        .toList();
  }

  @Override
  public void run(UUID jobId) {
    if (jobs.claim(jobId, TemplateImportStatus.PENDING, TemplateImportStatus.RUNNING, Instant.now())
        == 0) {
      return;
    }
    running.acquireUninterruptibly();
    try {
      execute(jobId);
    } finally {
      running.release();
    }
  }

  private void execute(UUID jobId) {
    TemplateImportJob job = jobs.findWithWorkspaceById(jobId).orElse(null);
    if (job == null) return;
    try {
      if (job.getRequestedBy() == null) {
        throw new ConflictException("The person who started this import no longer exists");
      }
      String[] repo = job.getRepository().split("/", 2);
      FetchedTemplate fetched =
          provisioner.fetchFromGithub(
              job.getInstallationId(), repo[0], repo[1], job.getRef(), job.getPath());
      ImportResult result =
          imports.importArchive(
              job.getWorkspace(),
              job.getRequestedBy(),
              new ByteArrayInputStream(fetched.archive()),
              new Source(
                  TemplateSourceType.GITHUB, job.getRepository(), job.getRef(), job.getPath()));
      finish(
          jobId,
          j -> {
            j.setStatus(TemplateImportStatus.SUCCEEDED);
            j.setCommitSha(fetched.commitSha());
            j.setTemplateVersion(result.version());
            j.setUnchanged(result.unchanged());
            j.setMessage(null);
            j.setIssues(write(result.warnings()));
          });
    } catch (TemplateRejectedException e) {
      fail(jobId, e.getMessage(), e.getIssues());
    } catch (ConflictException | PreviewUnavailableException e) {
      fail(jobId, e.getMessage(), List.of());
    } catch (RuntimeException e) {
      log.error("Template import {} failed", jobId, e);
      fail(jobId, "The import failed unexpectedly", List.of());
    }
  }

  private void fail(UUID jobId, String message, List<Issue> issues) {
    finish(
        jobId,
        j -> {
          j.setStatus(TemplateImportStatus.FAILED);
          j.setMessage(truncate(message));
          j.setIssues(issues.isEmpty() ? null : write(issues));
        });
  }

  private void finish(UUID jobId, Consumer<TemplateImportJob> change) {
    transactions.executeWithoutResult(
        _ -> jobs.findById(jobId).ifPresent(j -> change.accept(jobs.save(j))));
  }

  @Scheduled(fixedDelayString = "${devforge.templates.import-sweep:60s}")
  public void failStale() {
    int failed =
        jobs.failStale(
            OPEN,
            TemplateImportStatus.FAILED,
            "The import was interrupted; start it again",
            Instant.now().minus(STALE_AFTER),
            Instant.now());
    if (failed > 0) log.warn("Failed {} interrupted template import(s)", failed);
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }

  private TemplateImportJobResponse toResponse(TemplateImportJob job) {
    TemplateVersion version = job.getTemplateVersion();
    return new TemplateImportJobResponse(
        job.getId(),
        job.getRepository(),
        job.getRef(),
        job.getPath(),
        job.getStatus(),
        job.getCommitSha(),
        version == null ? null : version.getTemplate().getId(),
        version == null ? null : version.getId(),
        version == null ? null : version.getVersion(),
        job.isUnchanged(),
        job.getMessage(),
        read(job.getIssues()),
        job.getCreatedAt(),
        job.getUpdatedAt());
  }

  private String write(List<Issue> issues) {
    return issues == null || issues.isEmpty() ? null : json.writeValueAsString(issues);
  }

  private List<Issue> read(String issues) {
    if (issues == null || issues.isBlank()) return List.of();
    return json.readValue(issues, new TypeReference<List<Issue>>() {});
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static String truncate(String message) {
    if (message == null) return null;
    return message.length() > 1000 ? message.substring(0, 1000) : message;
  }
}
