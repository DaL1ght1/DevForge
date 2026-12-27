package com.example.devforge.upgrade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditEventRepository;
import com.example.devforge.client.ProvisionerClient.RenderResponse;
import com.example.devforge.client.ProvisionerClient.RenderedFile;
import com.example.devforge.client.ProvisionerPreviewClient;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.ProvisionerTemplateClient.UpgradeRequest;
import com.example.devforge.client.ProvisionerTemplateClient.UpgradeResult;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.WorkspaceCreationDto;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.ProvisioningJob;
import com.example.devforge.entity.ProvisioningStatus;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.exception.AppServiceNotFoundException;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.upgrade.UpgradeDiff.Change;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class ServiceUpgradesIntegrationTest {

  private static final String MANIFEST =
      """
      name: upgrade
      version: %s
      language: JAVA
      framework: SPRING_BOOT
      buildTool: MAVEN
      variables:
        - name: JAVA_VERSION
          label: Java version
          options: [%s]
          default: "21"
      """;

  @MockitoBean KeycloakAdminClient keycloakAdminClient;
  @MockitoBean ProvisionerPreviewClient renderer;
  @MockitoBean ProvisionerTemplateClient provisioner;

  @Autowired private ServiceUpgrades upgrades;
  @Autowired private UserRepository users;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;
  @Autowired private AppTemplateRepository templates;
  @Autowired private TemplateVersionRepository versions;
  @Autowired private AppServiceRepository services;
  @Autowired private ProvisioningJobRepository jobs;
  @Autowired private AuditEventRepository auditEvents;

  private User owner;
  private Workspace team;
  private AppTemplate template;
  private TemplateVersion v1;

  @BeforeEach
  void setUp() {
    owner = saveUser();
    team =
        workspaceRepository
            .findById(
                workspaces
                    .createOrganization(
                        owner.getKeycloakId(), new WorkspaceCreationDto("u " + id()))
                    .id())
            .orElseThrow();
    template =
        templates.save(
            AppTemplate.builder()
                .name("up-" + id().substring(0, 8))
                .stableKey("up_" + id())
                .language(TemplateLanguage.JAVA)
                .framework(TemplateFramework.SPRING_BOOT)
                .buildTool(BuildTool.MAVEN)
                .workspace(team)
                .visibility(TemplateVisibility.PRIVATE)
                .sourceType(TemplateSourceType.UPLOAD)
                .build());
    v1 = saveVersion("1.0.0", "\"17\", \"21\"", true);
    when(renderer.render(argThat(r -> r != null && "1.0.0".equals(r.templateVersion()))))
        .thenReturn(
            files(file("pom.xml", "a"), file("README.md", "same"), file("old.txt", "gone soon")));
    when(renderer.render(argThat(r -> r != null && "1.1.0".equals(r.templateVersion()))))
        .thenReturn(
            files(file("pom.xml", "b"), file("README.md", "same"), file("compose.yaml", "new")));
  }

  @Test
  void aServiceOnTheCurrentVersionIsUpToDate() {
    AppService service = saveService("{\"variables\":{\"JAVA_VERSION\":\"21\"},\"features\":{}}");

    UpgradeStatus status = upgrades.status(service.getId(), owner.getKeycloakId(), false);

    assertThat(status.available()).isFalse();
    assertThat(status.currentVersion()).isEqualTo("1.0.0");
    assertThatThrownBy(() -> upgrades.diff(service.getId(), owner.getKeycloakId(), false))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("latest version");
  }

  @Test
  void aNewerPublishedVersionShowsWhatWouldChange() {
    AppService service = saveService("{\"variables\":{\"JAVA_VERSION\":\"21\"},\"features\":{}}");
    publishNext("\"17\", \"21\"");

    UpgradeStatus status = upgrades.status(service.getId(), owner.getKeycloakId(), false);
    UpgradeDiff diff = upgrades.diff(service.getId(), owner.getKeycloakId(), false);

    assertThat(status.available()).isTrue();
    assertThat(status.latestVersion()).isEqualTo("1.1.0");
    assertThat(status.comparable()).isTrue();
    assertThat(diff.changes())
        .extracting(UpgradeDiff.FileChange::path, UpgradeDiff.FileChange::change)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("compose.yaml", Change.ADDED),
            org.assertj.core.groups.Tuple.tuple("old.txt", Change.REMOVED),
            org.assertj.core.groups.Tuple.tuple("pom.xml", Change.MODIFIED));
    assertThat(diff.unchanged()).isEqualTo(1);
    assertThat(diff.fromPreviewId()).isNotEqualTo(diff.toPreviewId());
  }

  @Test
  void optionsThatNoLongerFitAreReported() {
    AppService service = saveService("{\"variables\":{\"JAVA_VERSION\":\"17\"},\"features\":{}}");
    publishNext("\"21\"");

    assertThatThrownBy(() -> upgrades.diff(service.getId(), owner.getKeycloakId(), false))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("do not fit version 1.1.0");
  }

  @Test
  void servicesWithUnknownOptionsCannotBeCompared() {
    AppService service = saveService(null);
    publishNext("\"17\", \"21\"");

    assertThat(upgrades.status(service.getId(), owner.getKeycloakId(), false).comparable())
        .isFalse();
    assertThatThrownBy(() -> upgrades.diff(service.getId(), owner.getKeycloakId(), false))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void outsidersCannotSeeUpgrades() {
    AppService service = saveService(null);

    assertThatThrownBy(() -> upgrades.status(service.getId(), saveUser().getKeycloakId(), false))
        .isInstanceOf(AppServiceNotFoundException.class);
  }

  @Test
  void anUpdateIsProposedAsAPullRequestAndRemembered() {
    AppService service = pushedService();
    publishNext("\"17\", \"21\"");
    when(provisioner.openUpgrade(any()))
        .thenReturn(
            new UpgradeResult(
                false,
                12,
                "https://github.com/acme/svc/pull/12",
                false,
                "devforge/update-1.1.0",
                3,
                List.of("pom.xml"),
                List.of()));

    var outcome = upgrades.openPullRequest(service.getId(), owner.getKeycloakId(), false);

    assertThat(outcome.url()).isEqualTo("https://github.com/acme/svc/pull/12");
    assertThat(outcome.conflicts()).containsExactly("pom.xml");
    ArgumentCaptor<UpgradeRequest> sent = ArgumentCaptor.forClass(UpgradeRequest.class);
    verify(provisioner).openUpgrade(sent.capture());
    assertThat(sent.getValue().installationId()).isEqualTo(77L);
    assertThat(sent.getValue().repositoryId()).isEqualTo(4242L);
    assertThat(sent.getValue().from().templateVersion()).isEqualTo("1.0.0");
    assertThat(sent.getValue().to().templateVersion()).isEqualTo("1.1.0");
    assertThat(sent.getValue().to().variables()).containsEntry("JAVA_VERSION", "21");

    UpgradeStatus status = upgrades.status(service.getId(), owner.getKeycloakId(), false);
    assertThat(status.pullRequestUrl()).isEqualTo("https://github.com/acme/svc/pull/12");
    assertThat(status.canOpenPullRequest()).isTrue();
    assertThat(auditEvents.findAll())
        .anyMatch(
            e ->
                e.getAction() == AuditAction.SERVICE_UPDATE_PROPOSED
                    && service.getId().equals(e.getResourceId()));
  }

  @Test
  void aRepositoryThatAlreadyHasTheChangesIsNotRecorded() {
    AppService service = pushedService();
    publishNext("\"17\", \"21\"");
    when(provisioner.openUpgrade(any()))
        .thenReturn(new UpgradeResult(true, 0, null, false, null, 0, List.of(), List.of()));

    assertThat(upgrades.openPullRequest(service.getId(), owner.getKeycloakId(), false).upToDate())
        .isTrue();
    assertThat(services.findById(service.getId()).orElseThrow().getUpdatePullRequestUrl()).isNull();
  }

  @Test
  void servicesWithoutARepositoryCannotOpenAPullRequest() {
    AppService service = saveService("{\"variables\":{\"JAVA_VERSION\":\"21\"},\"features\":{}}");
    publishNext("\"17\", \"21\"");

    assertThat(upgrades.status(service.getId(), owner.getKeycloakId(), false).canOpenPullRequest())
        .isFalse();
    assertThatThrownBy(
            () -> upgrades.openPullRequest(service.getId(), owner.getKeycloakId(), false))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("repository");
    verify(provisioner, never()).openUpgrade(any());
  }

  private AppService pushedService() {
    AppService service = saveService("{\"variables\":{\"JAVA_VERSION\":\"21\"},\"features\":{}}");
    service.setRepositoryId(4242L);
    service.setRepositoryOwner("acme");
    services.save(service);
    jobs.save(
        ProvisioningJob.builder()
            .service(service)
            .status(ProvisioningStatus.COMPLETED)
            .installationId(77L)
            .build());
    return service;
  }

  private void publishNext(String javaOptions) {
    v1.setActive(false);
    versions.saveAndFlush(v1);
    saveVersion("1.1.0", javaOptions, true);
  }

  private TemplateVersion saveVersion(String version, String javaOptions, boolean active) {
    return versions.saveAndFlush(
        TemplateVersion.builder()
            .template(template)
            .version(version)
            .sourcePath("upload")
            .contentHash(id() + id().substring(0, 32))
            .manifest(MANIFEST.formatted(version, javaOptions))
            .artifactReference("upload")
            .status(TemplateVersionStatus.PUBLISHED)
            .active(active)
            .build());
  }

  private AppService saveService(String selection) {
    return services.save(
        AppService.builder()
            .name("svc-" + id().substring(0, 6))
            .templateVersion(v1)
            .owner(owner)
            .workspace(team)
            .status(ServiceStatus.PUSHED)
            .selection(selection)
            .build());
  }

  private static RenderResponse files(RenderedFile... files) {
    return new RenderResponse(List.of(files), files.length);
  }

  private static RenderedFile file(String path, String content) {
    return new RenderedFile(
        path, "base", content.length(), false, content, false, "h-" + content.hashCode());
  }

  private User saveUser() {
    String id = id();
    return users.save(
        User.builder()
            .keycloakId(UUID.randomUUID())
            .username("u" + id.substring(0, 12))
            .email(id + "@example.com")
            .firstName("Test")
            .lastName("User")
            .build());
  }

  private static String id() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
