package com.example.devforge.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.devforge.TestcontainersConfiguration;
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
import com.example.devforge.exception.ConflictException;
import com.example.devforge.repository.AppServiceRepository;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.repository.WorkspaceRepository;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.token.ApiTokenDtos.CreateTokenRequest;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ApiTokenIntegrationTest {

  @MockitoBean KeycloakAdminClient keycloakAdminClient;

  @Autowired private MockMvc mvc;
  @Autowired private ApiTokenService tokens;
  @Autowired private UserRepository users;
  @Autowired private WorkspaceService workspaces;
  @Autowired private WorkspaceRepository workspaceRepository;
  @Autowired private AppTemplateRepository templates;
  @Autowired private TemplateVersionRepository versions;
  @Autowired private AppServiceRepository services;
  @Autowired private JdbcTemplate jdbc;

  private User owner;
  private Workspace first;
  private Workspace second;
  private AppService inFirst;
  private AppService inSecond;

  @BeforeEach
  void setUp() {
    owner = saveUser();
    first = organization(owner);
    second = organization(owner);
    TemplateVersion version = saveVersion(first);
    inFirst = saveService(first, version);
    inSecond = saveService(second, version);
  }

  @Test
  void aTokenSeesOnlyItsOwnWorkspace() throws Exception {
    String token = create(Set.of(TokenScope.SERVICES_READ));

    String list =
        mvc.perform(get("/services").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(list).contains(inFirst.getId().toString());
    assertThat(list).doesNotContain(inSecond.getId().toString());

    mvc.perform(get("/services/" + inFirst.getId()).header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    mvc.perform(get("/services/" + inSecond.getId()).header("Authorization", "Bearer " + token))
        .andExpect(status().isNotFound());
    mvc.perform(
            get("/services")
                .param("workspaceId", second.getId().toString())
                .header("Authorization", "Bearer " + token))
        .andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(403, 404));

    String workspacesJson =
        mvc.perform(get("/workspaces").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(workspacesJson).contains(first.getId().toString());
    assertThat(workspacesJson).doesNotContain(second.getId().toString());
  }

  @Test
  void scopesLimitWhatATokenCanCall() throws Exception {
    String token = create(Set.of(TokenScope.SERVICES_READ));

    mvc.perform(
            post("/services/" + inFirst.getId() + "/retry")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/templates").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(get("/tokens").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/tokens")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"name\":\"x\",\"workspaceId\":\""
                        + first.getId()
                        + "\",\"scopes\":[\"services:write\"]}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/admin/templates").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());
  }

  @Test
  void revokedExpiredAndUnknownTokensAreRejected() throws Exception {
    var created =
        tokens.create(
            owner.getKeycloakId(),
            new CreateTokenRequest("ci", first.getId(), Set.of(TokenScope.SERVICES_READ), 30));
    mvc.perform(get("/services").header("Authorization", "Bearer " + created.secret()))
        .andExpect(status().isOk());

    tokens.revoke(owner.getKeycloakId(), created.token().id());
    mvc.perform(get("/services").header("Authorization", "Bearer " + created.secret()))
        .andExpect(status().isUnauthorized());

    String expiring = create(Set.of(TokenScope.SERVICES_READ));
    jdbc.update(
        "UPDATE api_token SET expires_at = now() - interval '1 minute' WHERE token_hash = ?",
        ApiTokenDecoder.hash(expiring));
    mvc.perform(get("/services").header("Authorization", "Bearer " + expiring))
        .andExpect(status().isUnauthorized());

    mvc.perform(get("/services").header("Authorization", "Bearer dfp_notarealtoken"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void onlyTheHashIsStoredAndUseIsRecorded() throws Exception {
    String token = create(Set.of(TokenScope.SERVICES_READ));
    assertThat(token).startsWith("dfp_").hasSizeGreaterThan(40);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM api_token WHERE token_hash = ? OR token_hash = ?",
                Integer.class,
                token,
                ApiTokenDecoder.hash(token)))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM api_token WHERE token_hash = ?", Integer.class, token))
        .isZero();

    mvc.perform(get("/services").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "SELECT last_used_at IS NOT NULL FROM api_token WHERE token_hash = ?",
                Boolean.class,
                ApiTokenDecoder.hash(token)))
        .isTrue();
  }

  @Test
  void tokensNeedMembershipAndAreCapped() {
    User outsider = saveUser();
    assertThatThrownBy(
            () ->
                tokens.create(
                    outsider.getKeycloakId(),
                    new CreateTokenRequest(
                        "x", first.getId(), Set.of(TokenScope.SERVICES_READ), null)))
        .isInstanceOf(RuntimeException.class);

    for (int i = 0; i < ApiTokenService.MAX_ACTIVE; i++) create(Set.of(TokenScope.SERVICES_READ));
    assertThatThrownBy(() -> create(Set.of(TokenScope.SERVICES_READ)))
        .isInstanceOf(ConflictException.class);
    assertThat(tokens.list(outsider.getKeycloakId())).isEmpty();
  }

  private String create(Set<TokenScope> scopes) {
    return tokens
        .create(owner.getKeycloakId(), new CreateTokenRequest("t", first.getId(), scopes, null))
        .secret();
  }

  private Workspace organization(User user) {
    return workspaceRepository
        .findById(
            workspaces
                .createOrganization(user.getKeycloakId(), new WorkspaceCreationDto("t " + id()))
                .id())
        .orElseThrow();
  }

  private TemplateVersion saveVersion(Workspace workspace) {
    AppTemplate template =
        templates.save(
            AppTemplate.builder()
                .name("tpl-" + id().substring(0, 8))
                .stableKey("t_" + id())
                .language(TemplateLanguage.JAVA)
                .framework(TemplateFramework.SPRING_BOOT)
                .buildTool(BuildTool.MAVEN)
                .workspace(workspace)
                .visibility(TemplateVisibility.PRIVATE)
                .sourceType(TemplateSourceType.UPLOAD)
                .build());
    return versions.saveAndFlush(
        TemplateVersion.builder()
            .template(template)
            .version("1.0.0")
            .sourcePath("upload")
            .contentHash(id() + id().substring(0, 32))
            .manifest(
                "name: n\nversion: 1.0.0\nlanguage: JAVA\nframework: SPRING_BOOT\nbuildTool: MAVEN\n")
            .artifactReference("upload")
            .status(TemplateVersionStatus.PUBLISHED)
            .active(true)
            .build());
  }

  private AppService saveService(Workspace workspace, TemplateVersion version) {
    return services.save(
        AppService.builder()
            .name("svc-" + id().substring(0, 6))
            .templateVersion(version)
            .owner(owner)
            .workspace(workspace)
            .status(ServiceStatus.PUSHED)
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
