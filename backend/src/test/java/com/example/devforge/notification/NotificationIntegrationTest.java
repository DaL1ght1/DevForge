package com.example.devforge.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.WorkspaceCreationDto;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.ServiceStatus;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.notification.NotificationDtos.SlackSettingsRequest;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.service.implementation.KafkaServiceImplementation;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest(
    properties =
        "devforge.github.token-encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=")
class NotificationIntegrationTest {

  private static final String WEBHOOK = "https://hooks.slack.com/services/T000/B000/abcdefghij";

  @MockitoBean KeycloakAdminClient keycloakAdminClient;
  @MockitoBean SlackClient slack;

  @Autowired private NotificationService notifications;
  @Autowired private Notifier notifier;
  @Autowired private KafkaServiceImplementation kafka;
  @Autowired private UserRepository users;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;
  @Autowired private AppTemplateRepository templates;
  @Autowired private TemplateVersionRepository versions;
  @Autowired private AppServiceRepository services;
  @Autowired private TransactionTemplate transactions;

  private User owner;
  private Workspace team;
  private AppTemplate template;
  private TemplateVersion v1;

  @BeforeEach
  void setUp() {
    org.mockito.Mockito.when(
            slack.send(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
        .thenReturn(true);
    owner = saveUser();
    team =
        workspaceRepository
            .findById(
                workspaces
                    .createOrganization(
                        owner.getKeycloakId(), new WorkspaceCreationDto("n " + id()))
                    .id())
            .orElseThrow();
    template =
        templates.save(
            AppTemplate.builder()
                .name("tpl-" + id().substring(0, 8))
                .stableKey("n_" + id())
                .language(TemplateLanguage.JAVA)
                .framework(TemplateFramework.SPRING_BOOT)
                .buildTool(BuildTool.MAVEN)
                .workspace(team)
                .visibility(TemplateVisibility.PRIVATE)
                .sourceType(TemplateSourceType.UPLOAD)
                .build());
    v1 = saveVersion("1.0.0");
  }

  @Test
  void aPushedServiceNotifiesItsOwnerAndTheWorkspaceSlack() {
    notifications.updateSlack(
        owner.getKeycloakId(),
        team.getId(),
        new SlackSettingsRequest(WEBHOOK, EnumSet.allOf(NotificationType.class)));
    AppService service = saveService(ServiceStatus.CREATING);

    kafka.listenProvisionResponse(
        new ProvisionerClient.ProvisionResponse(
            null,
            service.getId(),
            null,
            service.getName(),
            null,
            "https://github.com/acme/" + service.getName(),
            7L,
            "COMPLETED",
            null));

    var feed = notifications.feed(owner.getKeycloakId());
    assertThat(feed.unread()).isEqualTo(1);
    assertThat(feed.items().getFirst().type()).isEqualTo(NotificationType.SERVICE_READY);
    assertThat(feed.items().getFirst().link()).isEqualTo("/services/" + service.getId());
    verify(slack, timeout(2000)).sendLater(eq(WEBHOOK), contains(service.getName()));

    notifications.markAllRead(owner.getKeycloakId());
    assertThat(notifications.feed(owner.getKeycloakId()).unread()).isZero();
  }

  @Test
  void disabledEventsAreNotSentToSlack() {
    notifications.updateSlack(
        owner.getKeycloakId(),
        team.getId(),
        new SlackSettingsRequest(WEBHOOK, Set.of(NotificationType.TEMPLATE_UPDATE)));
    AppService service = saveService(ServiceStatus.CREATING);

    kafka.listenProvisionResponse(
        new ProvisionerClient.ProvisionResponse(
            null, service.getId(), null, service.getName(), null, null, null, "FAILED", "boom"));

    assertThat(notifications.feed(owner.getKeycloakId()).items().getFirst().type())
        .isEqualTo(NotificationType.PROVISIONING_FAILED);
    verify(slack, timeout(500).times(0))
        .sendLater(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
  }

  @Test
  void ownersOfServicesOnOlderVersionsHearAboutANewOne() {
    saveService(ServiceStatus.PUSHED);
    saveService(ServiceStatus.PUSHED);
    v1.setActive(false);
    versions.saveAndFlush(v1);
    TemplateVersion v2 = saveVersion("1.1.0");

    transactions.executeWithoutResult(_ -> notifier.templateUpdated(v2));

    var items = notifications.feed(owner.getKeycloakId()).items();
    assertThat(items).hasSize(1);
    assertThat(items.getFirst().title()).isEqualTo(template.getName() + " 1.1.0 is available");
    assertThat(items.getFirst().body()).isEqualTo("2 of your services use an older version");
  }

  @Test
  void onlySlackWebhooksAreAcceptedAndOnlyAdminsManageThem() {
    assertThatThrownBy(
            () ->
                notifications.updateSlack(
                    owner.getKeycloakId(),
                    team.getId(),
                    new SlackSettingsRequest("http://169.254.169.254/latest", Set.of())))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> notifications.slackSettings(saveUser().getKeycloakId(), team.getId()))
        .isInstanceOf(RuntimeException.class);
    verify(slack, never())
        .sendLater(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
  }

  @Test
  void usersCannotMarkOtherPeoplesNotificationsRead() {
    AppService service = saveService(ServiceStatus.CREATING);
    kafka.listenProvisionResponse(
        new ProvisionerClient.ProvisionResponse(
            null,
            service.getId(),
            null,
            service.getName(),
            null,
            "https://x",
            1L,
            "COMPLETED",
            null));
    UUID id = notifications.feed(owner.getKeycloakId()).items().getFirst().id();

    notifications.markRead(saveUser().getKeycloakId(), id);

    assertThat(notifications.feed(owner.getKeycloakId()).unread()).isEqualTo(1);
  }

  private TemplateVersion saveVersion(String version) {
    return versions.saveAndFlush(
        TemplateVersion.builder()
            .template(template)
            .version(version)
            .sourcePath("upload")
            .contentHash(id() + id().substring(0, 32))
            .manifest(
                "name: n\nversion: "
                    + version
                    + "\nlanguage: JAVA\nframework: SPRING_BOOT\nbuildTool: MAVEN\n")
            .artifactReference("upload")
            .status(TemplateVersionStatus.PUBLISHED)
            .active(true)
            .build());
  }

  private AppService saveService(ServiceStatus status) {
    return services.save(
        AppService.builder()
            .name("svc-" + id().substring(0, 6))
            .templateVersion(v1)
            .owner(owner)
            .workspace(team)
            .status(status)
            .build());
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
