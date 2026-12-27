package com.example.devforge.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.TemplateValidationReport;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import com.example.devforge.dto.TemplateScope;
import com.example.devforge.dto.WorkspaceCreationDto;
import com.example.devforge.dto.WorkspaceMemberAddDto;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.AppTemplateNotFoundException;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.exception.UnauthorizedAccessException;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.AppTemplateService;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.TemplateImportService.ImportResult;
import com.example.devforge.service.WorkspaceService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@SpringBootTest
class WorkspaceTemplateIntegrationTest {

  private static final String MANIFEST =
      """
      name: team
      version: 1.0.0
      language: JAVA
      framework: SPRING_BOOT
      buildTool: MAVEN
      description: Team template
      """;

  @MockitoBean KeycloakAdminClient keycloakAdminClient;
  @MockitoBean ProvisionerTemplateClient provisioner;

  @Autowired private TemplateImportService imports;

  @Autowired private UserRepository users;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;
  @Autowired private AppTemplateRepository templates;
  @Autowired private TemplateVersionRepository versions;
  @Autowired private AppTemplateService templateService;
  @Autowired private TemplateAccess access;

  private User owner;
  private User member;
  private User outsider;
  private Workspace team;
  private AppTemplate template;
  private TemplateVersion published;
  private TemplateVersion draft;

  @BeforeEach
  void setUp() {
    owner = saveUser();
    member = saveUser();
    outsider = saveUser();
    UUID teamId =
        workspaces
            .createOrganization(owner.getKeycloakId(), new WorkspaceCreationDto("team " + suffix()))
            .id();
    workspaces.addMember(
        teamId,
        owner.getKeycloakId(),
        new WorkspaceMemberAddDto(member.getUsername(), WorkspaceRole.MEMBER));
    team = workspaceRepository.findById(teamId).orElseThrow();
    template =
        templates.save(
            AppTemplate.builder()
                .name("team-" + suffix().substring(0, 8))
                .stableKey("team_" + suffix())
                .language(TemplateLanguage.JAVA)
                .framework(TemplateFramework.SPRING_BOOT)
                .buildTool(BuildTool.MAVEN)
                .workspace(team)
                .visibility(TemplateVisibility.PRIVATE)
                .sourceType(TemplateSourceType.UPLOAD)
                .createdBy(owner)
                .build());
    published = saveVersion("1.0.0", TemplateVersionStatus.PUBLISHED, true);
    draft = saveVersion("1.1.0", TemplateVersionStatus.DRAFT, false);
  }

  @Test
  void privateTemplatesAreListedOnlyInsideTheirWorkspace() {
    assertThat(listed(outsider, null, TemplateScope.ALL)).doesNotContain(template.getId());
    assertThat(listed(member, null, TemplateScope.ALL)).doesNotContain(template.getId());
    assertThat(listed(member, team.getId(), TemplateScope.ALL)).contains(template.getId());
    assertThat(listed(member, team.getId(), TemplateScope.WORKSPACE))
        .containsExactly(template.getId());
    assertThatThrownBy(() -> listed(outsider, team.getId(), TemplateScope.ALL))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void outsidersCannotOpenAPrivateTemplate() {
    assertThatThrownBy(
            () -> templateService.getTemplate(template.getId(), outsider.getKeycloakId()))
        .isInstanceOf(AppTemplateNotFoundException.class);
    assertThatThrownBy(
            () -> templateService.getOptions(published.getId(), outsider.getKeycloakId()))
        .isInstanceOf(AppTemplateNotFoundException.class);
    assertThat(templateService.getTemplate(template.getId(), member.getKeycloakId()).getId())
        .isEqualTo(template.getId());
  }

  @Test
  void draftsAreOnlyForWorkspaceAdmins() {
    assertThatThrownBy(() -> templateService.getOptions(draft.getId(), member.getKeycloakId()))
        .isInstanceOf(UnauthorizedAccessException.class);
    assertThat(templateService.getOptions(draft.getId(), owner.getKeycloakId()).templateVersionId())
        .isEqualTo(draft.getId());
    assertThat(templateService.listVersions(template.getId(), member.getKeycloakId()))
        .extracting(TemplateVersion::getId)
        .containsExactly(published.getId());
    assertThat(templateService.listVersions(template.getId(), owner.getKeycloakId()))
        .extracting(TemplateVersion::getId)
        .containsExactlyInAnyOrder(published.getId(), draft.getId());
  }

  @Test
  void publishingMovesTheActiveVersionAndDeprecatingMovesItBack() {
    assertThatThrownBy(
            () -> templateService.publish(template.getId(), draft.getId(), member.getKeycloakId()))
        .isInstanceOf(UnauthorizedAccessException.class);

    templateService.publish(template.getId(), draft.getId(), owner.getKeycloakId());

    assertThat(versions.findFirstByTemplateIdAndActiveTrue(template.getId()).orElseThrow().getId())
        .isEqualTo(draft.getId());
    assertThat(versions.findById(published.getId()).orElseThrow().isActive()).isFalse();

    templateService.deprecate(template.getId(), draft.getId(), owner.getKeycloakId());

    TemplateVersion deprecated = versions.findById(draft.getId()).orElseThrow();
    assertThat(deprecated.getStatus()).isEqualTo(TemplateVersionStatus.DEPRECATED);
    assertThat(versions.findFirstByTemplateIdAndActiveTrue(template.getId()).orElseThrow().getId())
        .isEqualTo(published.getId());
  }

  @Test
  void aTemplateBecomesPublicOnlyAfterReview() {
    templateService.requestVisibility(
        template.getId(), TemplateVisibility.PUBLIC, owner.getKeycloakId());

    assertThat(templates.findById(template.getId()).orElseThrow().getVisibility())
        .isEqualTo(TemplateVisibility.REVIEW);
    assertThat(listed(outsider, null, TemplateScope.PUBLIC)).doesNotContain(template.getId());

    templateService.review(template.getId(), true, owner.getKeycloakId());

    assertThat(listed(outsider, null, TemplateScope.PUBLIC)).contains(template.getId());
    assertThat(templateService.getTemplate(template.getId(), outsider.getKeycloakId()).getId())
        .isEqualTo(template.getId());
  }

  @Test
  void membersCannotChangeVisibility() {
    assertThatThrownBy(
            () ->
                templateService.requestVisibility(
                    template.getId(), TemplateVisibility.PUBLIC, member.getKeycloakId()))
        .isInstanceOf(UnauthorizedAccessException.class);
  }

  @Test
  void servicesCanOnlyUsePublishedVersionsOfTemplatesTheyMayUse() {
    Workspace personal = workspaces.getOrCreatePersonal(outsider);
    TemplateVersion publishedVersion = published;
    TemplateVersion draftVersion = draft;

    access.requireUsableIn(publishedVersion, team);
    assertThatThrownBy(() -> access.requireUsableIn(publishedVersion, personal))
        .isInstanceOf(AppTemplateNotFoundException.class);
    assertThatThrownBy(() -> access.requireUsableIn(draftVersion, team))
        .isInstanceOf(InvalidTemplateSelectionException.class)
        .hasMessageContaining("draft");
  }

  private static final TemplateValidationReport CLEAN =
      new TemplateValidationReport(
          List.of(
              new TemplateValidationReport.Issue(
                  "warning", "template.yaml", "variable X is never used")),
          1,
          2,
          10);

  private static byte[] upload(String version, String name, String readme) throws IOException {
    String manifest =
        "schemaVersion: 2\nstableKey: team-svc\nname: \""
            + name
            + "\"\nversion: \""
            + version
            + "\"\nlanguage: JAVA\nframework: SPRING_BOOT\nbuildTool: MAVEN\n"
            + "description: Team service\nlogo: spring\n";
    return TemplateArchiveExtractorTest.zip(
        TemplateArchiveExtractorTest.files(
            "team-svc/template.yaml", manifest, "team-svc/base/README.md", readme));
  }

  private ImportResult importAs(User user, byte[] zip) {
    return imports.upload(team.getId(), user.getKeycloakId(), new ByteArrayInputStream(zip));
  }

  @Test
  void anUploadBecomesAPrivateDraftOfANewTemplate() throws IOException {
    when(provisioner.validate(any(), eq("team-svc"))).thenReturn(CLEAN);

    ImportResult result = importAs(owner, upload("1.0.0", "Team Svc", "hello"));

    assertThat(result.createdTemplate()).isTrue();
    assertThat(result.warnings()).hasSize(1);
    TemplateVersion version = versions.findById(result.version().getId()).orElseThrow();
    assertThat(version.getStatus()).isEqualTo(TemplateVersionStatus.DRAFT);
    assertThat(version.isActive()).isFalse();
    assertThat(version.getArtifactDigest()).hasSize(64);
    AppTemplate stored =
        templates.findByWorkspaceIdAndStableKey(team.getId(), "team-svc").orElseThrow();
    assertThat(stored.getVisibility()).isEqualTo(TemplateVisibility.PRIVATE);
    assertThat(stored.getSourceType()).isEqualTo(TemplateSourceType.UPLOAD);
    assertThat(listed(member, team.getId(), TemplateScope.ALL)).doesNotContain(stored.getId());
  }

  @Test
  void reuploadingIsIdempotentAndChangedContentNeedsANewVersion() throws IOException {
    when(provisioner.validate(any(), eq("team-svc"))).thenReturn(CLEAN);
    ImportResult first = importAs(owner, upload("1.0.0", "Team Svc", "hello"));

    ImportResult again = importAs(owner, upload("1.0.0", "Team Svc", "hello"));
    assertThat(again.unchanged()).isTrue();
    assertThat(again.version().getId()).isEqualTo(first.version().getId());

    assertThatThrownBy(() -> importAs(owner, upload("1.0.0", "Team Svc", "changed")))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("bump version");

    ImportResult next = importAs(owner, upload("1.1.0", "Team Svc", "changed"));
    assertThat(next.createdTemplate()).isFalse();
    assertThat(next.version().getTemplate().getId())
        .isEqualTo(first.version().getTemplate().getId());
  }

  @Test
  void templatesWithProblemsAreRejectedAndNothingIsStored() throws IOException {
    when(provisioner.validate(any(), eq("team-svc")))
        .thenReturn(
            new TemplateValidationReport(
                List.of(
                    new TemplateValidationReport.Issue(
                        "error", "base/a.tmpl", "uses .Vars.X, which is not declared")),
                0,
                2,
                10));

    assertThatThrownBy(() -> importAs(owner, upload("1.0.0", "Team Svc", "hello")))
        .isInstanceOfSatisfying(
            TemplateRejectedException.class,
            e -> assertThat(e.getIssues()).extracting("path").containsExactly("base/a.tmpl"));
    assertThat(templates.findByWorkspaceIdAndStableKey(team.getId(), "team-svc")).isEmpty();
  }

  @Test
  void brokenManifestsAreRejectedBeforeTheProvisionerIsCalled() throws IOException {
    byte[] zip =
        TemplateArchiveExtractorTest.zip(
            TemplateArchiveExtractorTest.files("template.yaml", "name: [unclosed"));

    assertThatThrownBy(() -> importAs(owner, zip)).isInstanceOf(TemplateRejectedException.class);
  }

  @Test
  void onlyWorkspaceAdminsCanUpload() throws IOException {
    byte[] zip = upload("1.0.0", "Team Svc", "hello");

    assertThatThrownBy(() -> importAs(member, zip)).isInstanceOf(UnauthorizedAccessException.class);
  }

  @Test
  void publishingAnUploadMakesItUsableAndAppliesItsManifest() throws IOException {
    when(provisioner.validate(any(), eq("team-svc"))).thenReturn(CLEAN);
    ImportResult result = importAs(owner, upload("1.0.0", "Team Svc", "hello"));
    UUID templateId = result.version().getTemplate().getId();
    ImportResult renamed = importAs(owner, upload("1.1.0", "Team Svc Renamed", "v2"));

    templateService.publish(templateId, renamed.version().getId(), owner.getKeycloakId());

    assertThat(templates.findById(templateId).orElseThrow().getName())
        .isEqualTo("Team Svc Renamed");
    assertThat(listed(member, team.getId(), TemplateScope.ALL)).contains(templateId);
  }

  private List<UUID> listed(User user, UUID workspaceId, TemplateScope scope) {
    return templateService
        .listTemplates(user.getKeycloakId(), workspaceId, scope, PageRequest.of(0, 100))
        .map(AppTemplate::getId)
        .getContent();
  }

  private TemplateVersion saveVersion(
      String version, TemplateVersionStatus status, boolean active) {
    return versions.saveAndFlush(
        TemplateVersion.builder()
            .template(template)
            .version(version)
            .sourcePath("upload")
            .contentHash(suffix() + suffix().substring(0, 32))
            .manifest(MANIFEST)
            .artifactReference("upload")
            .status(status)
            .active(active)
            .build());
  }

  private User saveUser() {
    String id = suffix();
    return users.save(
        User.builder()
            .keycloakId(UUID.randomUUID())
            .username("u" + id.substring(0, 12))
            .email(id + "@example.com")
            .firstName("Test")
            .lastName("User")
            .build());
  }

  private static String suffix() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
