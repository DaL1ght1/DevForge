package com.example.devforge.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.example.devforge.TestArchives;
import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.TemplateValidationReport;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.WorkspaceCreationDto;
import com.example.devforge.dto.WorkspaceMemberAddDto;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.UnauthorizedAccessException;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.AppTemplateService;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.WorkspaceService;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class AuditIntegrationTest {

  @MockitoBean KeycloakAdminClient keycloakAdminClient;
  @MockitoBean ProvisionerTemplateClient provisioner;

  @Autowired private AuditQuery audit;
  @Autowired private AuditLog auditLog;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;
  @Autowired private UserRepository users;
  @Autowired private TemplateImportService imports;
  @Autowired private AppTemplateService templates;

  private User owner;
  private User member;
  private User outsider;
  private Workspace team;

  @BeforeEach
  void setUp() throws IOException {
    owner = saveUser();
    member = saveUser();
    outsider = saveUser();
    UUID teamId =
        workspaces
            .createOrganization(owner.getKeycloakId(), new WorkspaceCreationDto("audit " + id()))
            .id();
    team = workspaceRepository.findById(teamId).orElseThrow();
    workspaces.addMember(
        teamId,
        owner.getKeycloakId(),
        new WorkspaceMemberAddDto(member.getUsername(), WorkspaceRole.MEMBER));
    when(provisioner.validate(any(), anyString()))
        .thenReturn(new TemplateValidationReport(List.of(), 1, 1, 1));
    String key = "audit-" + id().substring(0, 8);
    var result =
        imports.upload(
            teamId,
            owner.getKeycloakId(),
            new ByteArrayInputStream(
                TestArchives.zip(
                    "template.yaml",
                    "schemaVersion: 2\nstableKey: "
                        + key
                        + "\nname: "
                        + key
                        + "\nversion: 1.0.0\nlanguage: JAVA\nframework: SPRING_BOOT\n"
                        + "buildTool: MAVEN\n",
                    "base/a.txt",
                    "a")));
    templates.publish(
        result.version().getTemplate().getId(), result.version().getId(), owner.getKeycloakId());
  }

  @Test
  void actionsAreRecordedNewestFirst() {
    AuditFeed feed = audit.workspaceFeed(team.getId(), member.getKeycloakId(), null, null, 30);

    assertThat(feed.items())
        .extracting(AuditEventResponse::action)
        .containsExactly(
            AuditAction.TEMPLATE_PUBLISHED,
            AuditAction.TEMPLATE_UPLOADED,
            AuditAction.MEMBER_ADDED,
            AuditAction.WORKSPACE_CREATED);
    AuditEventResponse added = feed.items().get(2);
    assertThat(added.actorName()).isEqualTo(owner.getUsername());
    assertThat(added.resourceName()).isEqualTo(member.getUsername());
    assertThat(added.details()).containsEntry("role", "MEMBER");
    assertThat(feed.nextCursor()).isNull();
  }

  @Test
  void cursorsWalkEveryEventExactlyOnce() {
    List<UUID> seen = new ArrayList<>();
    String cursor = null;
    do {
      AuditFeed page = audit.workspaceFeed(team.getId(), owner.getKeycloakId(), null, cursor, 1);
      assertThat(page.items()).hasSize(1);
      seen.add(page.items().getFirst().id());
      cursor = page.nextCursor();
    } while (cursor != null);

    assertThat(seen).hasSize(4).doesNotHaveDuplicates();
  }

  @Test
  void filtersNarrowTheFeed() {
    AuditFeed templateOnly =
        audit.workspaceFeed(
            team.getId(),
            owner.getKeycloakId(),
            new AuditFilter(null, AuditResource.TEMPLATE, null, null, null, null),
            null,
            30);
    AuditFeed byAction =
        audit.workspaceFeed(
            team.getId(),
            owner.getKeycloakId(),
            new AuditFilter(
                Set.of(AuditAction.MEMBER_ADDED), null, null, owner.getUsername(), null, null),
            null,
            30);

    assertThat(templateOnly.items()).hasSize(2);
    assertThat(byAction.items())
        .singleElement()
        .extracting(AuditEventResponse::action)
        .isEqualTo(AuditAction.MEMBER_ADDED);
  }

  @Test
  void onlyMembersReadAndOnlyAdminsExport() {
    assertThatThrownBy(
            () -> audit.workspaceFeed(team.getId(), outsider.getKeycloakId(), null, null, 30))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> audit.requireExporter(team.getId(), member.getKeycloakId()))
        .isInstanceOf(UnauthorizedAccessException.class);

    audit.requireExporter(team.getId(), owner.getKeycloakId());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    audit.exportCsv(team.getId(), null, out);
    String[] lines = out.toString(StandardCharsets.UTF_8).split("\n");

    assertThat(lines[0]).startsWith("time,actor,action");
    assertThat(lines).hasSize(5);
    assertThat(lines[1]).contains("TEMPLATE_PUBLISHED");
  }

  @Test
  void eventsCannotBeWrittenOutsideTheActionsTransaction() {
    assertThatThrownBy(
            () ->
                auditLog.record(
                    team,
                    owner,
                    AuditAction.SERVICE_CREATED,
                    new AuditLog.Target(AuditResource.SERVICE, UUID.randomUUID(), "x")))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  @Test
  void csvCellsCannotStartFormulas() {
    assertThat(AuditQuery.csv("=HYPERLINK(1)")).isEqualTo("\"'=HYPERLINK(1)\"");
    assertThat(AuditQuery.csv("a,b")).isEqualTo("\"a,b\"");
    assertThat(AuditQuery.csv("plain")).isEqualTo("plain");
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
