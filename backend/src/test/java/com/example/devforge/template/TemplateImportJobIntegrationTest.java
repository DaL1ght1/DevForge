package com.example.devforge.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.ProvisionerTemplateClient.FetchedTemplate;
import com.example.devforge.client.TemplateValidationReport;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.TemplateImportJobResponse;
import com.example.devforge.dto.TemplateImportRequest;
import com.example.devforge.dto.WorkspaceCreationDto;
import com.example.devforge.dto.WorkspaceMemberAddDto;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.GithubAccountType;
import com.example.devforge.entity.GithubInstallation;
import com.example.devforge.entity.TemplateImportJob;
import com.example.devforge.entity.TemplateImportStatus;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.exception.UnauthorizedAccessException;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.GithubInstallationRepository;
import com.example.devforge.repository.TemplateImportJobRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.TemplateImportJobService;
import com.example.devforge.service.WorkspaceService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class TemplateImportJobIntegrationTest {

  private static final TemplateValidationReport CLEAN =
      new TemplateValidationReport(List.of(), 1, 2, 10);

  @MockitoBean KeycloakAdminClient keycloakAdminClient;
  @MockitoBean ProvisionerTemplateClient provisioner;

  @Autowired private TemplateImportJobService importJobs;
  @Autowired private TemplateImportJobRepository jobRepository;
  @Autowired private GithubInstallationRepository installations;
  @Autowired private AppTemplateRepository templates;
  @Autowired private UserRepository users;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;

  private User owner;
  private User member;
  private Workspace team;
  private long installationId;
  private final String key = "gh-" + UUID.randomUUID().toString().substring(0, 8);

  @BeforeEach
  void setUp() {
    owner = saveUser();
    member = saveUser();
    UUID teamId =
        workspaces
            .createOrganization(owner.getKeycloakId(), new WorkspaceCreationDto("t " + key))
            .id();
    workspaces.addMember(
        teamId,
        owner.getKeycloakId(),
        new WorkspaceMemberAddDto(member.getUsername(), WorkspaceRole.MEMBER));
    team = workspaceRepository.findById(teamId).orElseThrow();
    installationId = ThreadLocalRandom.current().nextLong(1_000_000, Long.MAX_VALUE);
    installations.save(
        GithubInstallation.builder()
            .installationId(installationId)
            .accountId(42)
            .accountLogin("acme")
            .accountType(GithubAccountType.ORGANIZATION)
            .workspace(team)
            .connectedBy(owner)
            .build());
  }

  private byte[] templateZip(String version) throws IOException {
    String manifest =
        "schemaVersion: 2\nstableKey: "
            + key
            + "\nname: \""
            + key
            + "\"\nversion: \""
            + version
            + "\"\nlanguage: JAVA\nframework: SPRING_BOOT\nbuildTool: MAVEN\n";
    return TemplateArchiveExtractorTest.zip(
        TemplateArchiveExtractorTest.files("template.yaml", manifest, "base/README.md", "hi"));
  }

  private TemplateImportJobResponse startAndWait(String ref) {
    TemplateImportJobResponse started =
        importJobs.start(
            team.getId(),
            owner.getKeycloakId(),
            new TemplateImportRequest("acme/templates", ref, "services/api"));
    assertThat(started.status()).isEqualTo(TemplateImportStatus.PENDING);
    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () ->
                importJobs.get(team.getId(), started.id(), owner.getKeycloakId()).status()
                        != TemplateImportStatus.PENDING
                    && importJobs.get(team.getId(), started.id(), owner.getKeycloakId()).status()
                        != TemplateImportStatus.RUNNING);
    return importJobs.get(team.getId(), started.id(), owner.getKeycloakId());
  }

  @Test
  void anImportRunsInTheBackgroundAndCreatesAGithubDraft() throws IOException {
    when(provisioner.fetchFromGithub(
            eq(installationId), eq("acme"), eq("templates"), eq("main"), eq("services/api")))
        .thenReturn(new FetchedTemplate(templateZip("1.0.0"), "abc123"));
    when(provisioner.validate(any(), eq(key))).thenReturn(CLEAN);

    TemplateImportJobResponse done = startAndWait("main");

    assertThat(done.status()).isEqualTo(TemplateImportStatus.SUCCEEDED);
    assertThat(done.commitSha()).isEqualTo("abc123");
    assertThat(done.version()).isEqualTo("1.0.0");
    AppTemplate stored = templates.findByWorkspaceIdAndStableKey(team.getId(), key).orElseThrow();
    assertThat(stored.getSourceType()).isEqualTo(TemplateSourceType.GITHUB);
    assertThat(stored.getSourceRepo()).isEqualTo("acme/templates");
    assertThat(stored.getSourcePath()).isEqualTo("services/api");
    assertThat(done.templateId()).isEqualTo(stored.getId());
    assertThat(importJobs.recent(team.getId(), owner.getKeycloakId()))
        .extracting(TemplateImportJobResponse::id)
        .contains(done.id());
  }

  @Test
  void rejectionsAreRecordedOnTheJob() {
    when(provisioner.fetchFromGithub(anyLong(), anyString(), anyString(), any(), any()))
        .thenThrow(new TemplateRejectedException("no template.yaml in that folder"));

    TemplateImportJobResponse done = startAndWait(null);

    assertThat(done.status()).isEqualTo(TemplateImportStatus.FAILED);
    assertThat(done.message()).isEqualTo("no template.yaml in that folder");
    assertThat(templates.findByWorkspaceIdAndStableKey(team.getId(), key)).isEmpty();
  }

  @Test
  void onlyAdminsOfAConnectedWorkspaceCanImport() {
    var request = new TemplateImportRequest("acme/templates", null, null);
    assertThatThrownBy(() -> importJobs.start(team.getId(), member.getKeycloakId(), request))
        .isInstanceOf(UnauthorizedAccessException.class);

    UUID personal =
        workspaces
            .createOrganization(owner.getKeycloakId(), new WorkspaceCreationDto("p " + key))
            .id();
    assertThatThrownBy(() -> importJobs.start(personal, owner.getKeycloakId(), request))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("Connect GitHub");
  }

  @Test
  void interruptedJobsAreFailedAndFreeTheWorkspace() {
    TemplateImportJob stuck =
        jobRepository.save(
            TemplateImportJob.builder()
                .workspace(team)
                .requestedBy(owner)
                .installationId(installationId)
                .repository("acme/templates")
                .status(TemplateImportStatus.RUNNING)
                .build());
    var request = new TemplateImportRequest("acme/templates", null, null);
    assertThatThrownBy(() -> importJobs.start(team.getId(), owner.getKeycloakId(), request))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("already running");

    jobRepository.failStale(
        List.of(TemplateImportStatus.PENDING, TemplateImportStatus.RUNNING),
        TemplateImportStatus.FAILED,
        "interrupted",
        Instant.now().plusSeconds(1),
        Instant.now());

    assertThat(jobRepository.findById(stuck.getId()).orElseThrow().getStatus())
        .isEqualTo(TemplateImportStatus.FAILED);
    importJobs.run(stuck.getId());
    assertThat(jobRepository.findById(stuck.getId()).orElseThrow().getStatus())
        .isEqualTo(TemplateImportStatus.FAILED);
  }

  private User saveUser() {
    String id = UUID.randomUUID().toString().replace("-", "");
    return users.save(
        User.builder()
            .keycloakId(UUID.randomUUID())
            .username("u" + id.substring(0, 12))
            .email(id + "@example.com")
            .firstName("Test")
            .lastName("User")
            .build());
  }
}
