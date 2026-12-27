package com.example.devforge.upgrade;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditLog.Target;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.ProvisionerTemplateClient.UpgradeRequest;
import com.example.devforge.client.ProvisionerTemplateClient.UpgradeResult;
import com.example.devforge.client.ServiceBlueprintResolver;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.dto.ServicePreviewResponse;
import com.example.devforge.dto.ServicePreviewResponse.PreviewFileEntry;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.OutboxEventRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.AppServiceService;
import com.example.devforge.service.ServicePreviewService;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.template.TemplateSelectionResolver.ResolvedSelection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Compares what a service was generated from with what the template's current version would
 * generate for the same options, and proposes the difference as a pull request. Renders and GitHub
 * calls run outside any database transaction.
 */
@Service
@RequiredArgsConstructor
public class ServiceUpgrades {

  private final AppServiceService services;
  private final AppServiceRepository serviceRepository;
  private final TemplateVersionRepository versions;
  private final ProvisioningJobRepository jobs;
  private final OutboxEventRepository outbox;
  private final ServicePreviewService previews;
  private final ServiceBlueprintResolver blueprints;
  private final ProvisionerTemplateClient provisioner;
  private final WorkspaceService workspaces;
  private final UserRepository users;
  private final AuditLog audit;
  private final TransactionTemplate transactions;
  private final JsonMapper json;

  record Snapshot(
      UUID serviceId,
      UUID workspaceId,
      String name,
      String description,
      TemplateVersion current,
      TemplateVersion latest,
      ResolvedSelection selection,
      boolean inApplication,
      Long repositoryId,
      Long installationId,
      String pullRequestUrl,
      String pullRequestVersion) {

    boolean available() {
      return latest != null
          && !latest.getId().equals(current.getId())
          && latest.getCreatedAt().isAfter(current.getCreatedAt());
    }

    boolean canOpenPullRequest() {
      return available()
          && selection != null
          && !inApplication
          && repositoryId != null
          && installationId != null;
    }

    String openPullRequest() {
      return latest != null && latest.getVersion().equals(pullRequestVersion)
          ? pullRequestUrl
          : null;
    }
  }

  public record PullRequestOutcome(
      boolean upToDate,
      String url,
      int number,
      boolean reused,
      int changed,
      List<String> conflicts,
      List<String> kept) {}

  public UpgradeStatus status(UUID serviceId, UUID keycloakId, boolean admin) {
    Snapshot s = snapshot(serviceId, keycloakId, admin);
    return new UpgradeStatus(
        s.current().getId(),
        s.current().getVersion(),
        s.latest() == null ? null : s.latest().getId(),
        s.latest() == null ? null : s.latest().getVersion(),
        s.available(),
        s.selection() != null,
        s.canOpenPullRequest(),
        s.openPullRequest());
  }

  public UpgradeDiff diff(UUID serviceId, UUID keycloakId, boolean admin) {
    Snapshot s = requireComparable(snapshot(serviceId, keycloakId, admin));
    ServicePreviewResponse from = previews.previewOwnService(keycloakId, dto(s, s.current()));
    ServicePreviewResponse to =
        fitting(s, () -> previews.previewOwnService(keycloakId, dto(s, s.latest())));
    return compare(s, from, to);
  }

  public PullRequestOutcome openPullRequest(UUID serviceId, UUID keycloakId, boolean admin) {
    Snapshot s = requireComparable(snapshot(serviceId, keycloakId, admin));
    if (!admin) workspaces.requireRole(s.workspaceId(), keycloakId, WorkspaceRole.ADMIN);
    if (s.inApplication()) {
      throw new ConflictException(
          "Pull requests for services inside an application are not supported yet");
    }
    if (s.repositoryId() == null || s.installationId() == null) {
      throw new ConflictException("DevForge does not know which repository holds this service");
    }
    UpgradeRequest request =
        transactions.execute(
            _ -> {
              ProvisionerClient.RenderRequest from =
                  blueprints.resolve(dto(s, s.current())).renderRequest();
              ProvisionerClient.RenderRequest to =
                  fitting(s, () -> blueprints.resolve(dto(s, s.latest())).renderRequest());
              return new UpgradeRequest(
                  s.installationId(),
                  s.repositoryId(),
                  s.current().getVersion(),
                  s.latest().getVersion(),
                  from,
                  to);
            });
    UpgradeResult result = provisioner.openUpgrade(request);
    if (!result.upToDate()) record(s, keycloakId, result);
    return new PullRequestOutcome(
        result.upToDate(),
        result.url(),
        result.number(),
        result.reused(),
        result.changed(),
        result.conflicts() == null ? List.of() : result.conflicts(),
        result.kept() == null ? List.of() : result.kept());
  }

  private void record(Snapshot s, UUID keycloakId, UpgradeResult result) {
    transactions.executeWithoutResult(
        _ -> {
          AppService service = serviceRepository.findById(s.serviceId()).orElseThrow();
          service.setUpdatePullRequestUrl(result.url());
          service.setUpdatePullRequestVersion(s.latest().getVersion());
          var actor = users.findByKeycloakId(keycloakId).orElse(null);
          audit.record(
              service.getWorkspace(),
              actor,
              AuditAction.SERVICE_UPDATE_PROPOSED,
              new Target(AuditResource.SERVICE, service.getId(), service.getName()),
              Map.of(
                  "from", s.current().getVersion(),
                  "to", s.latest().getVersion(),
                  "pullRequest", String.valueOf(result.url()),
                  "conflicts", result.conflicts() == null ? 0 : result.conflicts().size()));
        });
  }

  private static Snapshot requireComparable(Snapshot s) {
    if (!s.available()) throw new ConflictException("This service is on the latest version");
    if (s.selection() == null) {
      throw new ConflictException(
          "DevForge does not know which options this service was created with");
    }
    return s;
  }

  private static <T> T fitting(Snapshot s, java.util.function.Supplier<T> render) {
    try {
      return render.get();
    } catch (InvalidTemplateSelectionException e) {
      throw new ConflictException(
          "This service's options do not fit version "
              + s.latest().getVersion()
              + ": "
              + e.getMessage());
    }
  }

  static UpgradeDiff compare(Snapshot s, ServicePreviewResponse from, ServicePreviewResponse to) {
    Map<String, PreviewFileEntry> before = byPath(from.files());
    Map<String, PreviewFileEntry> after = byPath(to.files());
    List<UpgradeDiff.FileChange> changes = new ArrayList<>();
    int unchanged = 0;
    for (PreviewFileEntry f : after.values()) {
      PreviewFileEntry old = before.get(f.path());
      if (old == null) {
        changes.add(change(f, UpgradeDiff.Change.ADDED));
      } else if (old.sha256() == null || !old.sha256().equals(f.sha256())) {
        changes.add(change(f, UpgradeDiff.Change.MODIFIED));
      } else {
        unchanged++;
      }
    }
    for (PreviewFileEntry f : before.values()) {
      if (!after.containsKey(f.path())) changes.add(change(f, UpgradeDiff.Change.REMOVED));
    }
    changes.sort(Comparator.comparing(UpgradeDiff.FileChange::path));
    return new UpgradeDiff(
        s.current().getVersion(),
        s.latest().getVersion(),
        from.previewId(),
        to.previewId(),
        changes,
        unchanged);
  }

  private static UpgradeDiff.FileChange change(PreviewFileEntry f, UpgradeDiff.Change change) {
    return new UpgradeDiff.FileChange(f.path(), change, f.binary(), f.size());
  }

  private static Map<String, PreviewFileEntry> byPath(List<PreviewFileEntry> files) {
    return files.stream()
        .collect(Collectors.toMap(PreviewFileEntry::path, Function.identity(), (a, _) -> a));
  }

  private static AppServiceCreationDto dto(Snapshot s, TemplateVersion version) {
    return new AppServiceCreationDto(
        s.name(),
        s.description(),
        version.getId(),
        null,
        s.selection().variables(),
        s.selection().features());
  }

  private Snapshot snapshot(UUID serviceId, UUID keycloakId, boolean admin) {
    return transactions.execute(
        _ -> {
          AppService service = services.getService(serviceId, keycloakId, admin);
          TemplateVersion current = service.getTemplateVersion();
          TemplateVersion latest =
              versions
                  .findFirstByTemplateIdAndActiveTrue(current.getTemplate().getId())
                  .filter(v -> usableBy(v, service))
                  .orElse(null);
          if (latest != null) latest.getTemplate().getName();
          current.getTemplate().getName();
          Optional<ProvisioningJob> job =
              jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
                  service.getId(), ProvisioningAction.PROVISION);
          return new Snapshot(
              service.getId(),
              service.getWorkspace().getId(),
              service.getName(),
              service.getDescription(),
              current,
              latest,
              selection(service, job).orElse(null),
              service.getApplication() != null,
              service.getStatus() == ServiceStatus.PUSHED ? service.getRepositoryId() : null,
              job.map(ProvisioningJob::getInstallationId).orElse(null),
              service.getUpdatePullRequestUrl(),
              service.getUpdatePullRequestVersion());
        });
  }

  private static boolean usableBy(TemplateVersion version, AppService service) {
    var template = version.getTemplate();
    return template.isShared()
        || template.getWorkspace().getId().equals(service.getWorkspace().getId());
  }

  private Optional<ResolvedSelection> selection(AppService service, Optional<ProvisioningJob> job) {
    if (service.getSelection() != null) {
      return Optional.of(json.readValue(service.getSelection(), ResolvedSelection.class));
    }
    if (service.getApplication() != null) return Optional.empty();
    return job.flatMap(j -> outbox.findFirstByJobIdOrderByCreatedAtDesc(j.getId()))
        .map(e -> json.readValue(e.getPayload(), ProvisionerClient.ProvisionRequest.class))
        .map(r -> new ResolvedSelection(r.variables(), r.features()));
  }
}
