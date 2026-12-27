package com.example.devforge.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.example.devforge.config.preview.PreviewProperties;
import com.example.devforge.exception.PreviewUnavailableException;
import com.example.devforge.exception.TemplateRejectedException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ProvisionerTemplateClientTest {

  private final PreviewProperties props =
      new PreviewProperties("http://provisioner.test", null, null, 0, 0, null);
  private final RestClient.Builder builder = RestClient.builder();
  private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  private final ProvisionerTemplateClient client =
      new ProvisionerTemplateClient(builder, props, "secret");

  @Test
  void validatePostsTheArchiveAndReadsTheGoReport() {
    server
        .expect(requestTo("http://provisioner.test/internal/validate?folder=team-svc"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-Internal-Token", "secret"))
        .andExpect(header("Content-Type", MediaType.APPLICATION_OCTET_STREAM_VALUE))
        .andRespond(
            withSuccess(
                """
                {"issues":[
                  {"severity":"error","path":"base/a.tmpl","message":"uses .Vars.X"},
                  {"severity":"warning","path":"template.yaml","message":"variable Y is never used"}],
                 "profiles":0,"files":3,"bytes":42}
                """,
                MediaType.APPLICATION_JSON));

    TemplateValidationReport report = client.validate(new byte[] {1, 2}, "team-svc");

    assertThat(report.errors())
        .extracting(TemplateValidationReport.Issue::path)
        .containsExactly("base/a.tmpl");
    assertThat(report.warnings()).hasSize(1);
    assertThat(report.files()).isEqualTo(3);
    server.verify();
  }

  @Test
  void validateToleratesAReportWithoutIssues() {
    server
        .expect(requestTo("http://provisioner.test/internal/validate?folder=t"))
        .andRespond(
            withSuccess(
                "{\"issues\":null,\"profiles\":2,\"files\":1,\"bytes\":1}",
                MediaType.APPLICATION_JSON));

    TemplateValidationReport report = client.validate(new byte[] {1}, "t");

    assertThat(report.errors()).isEmpty();
    assertThat(report.profiles()).isEqualTo(2);
  }

  @Test
  void validateFailuresMeanTheServiceIsUnavailable() {
    server
        .expect(requestTo("http://provisioner.test/internal/validate?folder=t"))
        .andRespond(withServerError());

    assertThatThrownBy(() -> client.validate(new byte[] {1}, "t"))
        .isInstanceOf(PreviewUnavailableException.class);
  }

  @Test
  void fetchesAGithubFolderAsAZipWithItsCommit() {
    HttpHeaders headers = new HttpHeaders();
    headers.add("X-Commit-Sha", "abc123");
    server
        .expect(requestTo("http://provisioner.test/internal/github/template"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-Internal-Token", "secret"))
        .andExpect(jsonPath("$.installationId").value(7))
        .andExpect(jsonPath("$.owner").value("acme"))
        .andExpect(jsonPath("$.ref").value(""))
        .andRespond(
            withSuccess(new byte[] {80, 75}, MediaType.APPLICATION_OCTET_STREAM).headers(headers));

    var fetched = client.fetchFromGithub(7, "acme", "templates", null, "svc");

    assertThat(fetched.archive()).containsExactly(80, 75);
    assertThat(fetched.commitSha()).isEqualTo("abc123");
    server.verify();
  }

  @Test
  void githubProblemsTheUserCanFixAreRejections() {
    server
        .expect(requestTo("http://provisioner.test/internal/github/template"))
        .andRespond(
            withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\":\"no template.yaml in that folder\"}"));

    assertThatThrownBy(() -> client.fetchFromGithub(7, "acme", "t", "main", "x"))
        .isInstanceOf(TemplateRejectedException.class)
        .hasMessage("no template.yaml in that folder");
  }

  @Test
  void githubOutagesMeanTheServiceIsUnavailable() {
    server
        .expect(requestTo("http://provisioner.test/internal/github/template"))
        .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

    assertThatThrownBy(() -> client.fetchFromGithub(7, "acme", "t", "main", "x"))
        .isInstanceOf(PreviewUnavailableException.class);
  }

  private static ProvisionerTemplateClient.UpgradeRequest upgrade() {
    ProvisionerClient.RenderRequest render =
        new ProvisionerClient.RenderRequest(
            "orders", "spring", "1.0.0", null, null, null, null, null, null, null);
    return new ProvisionerTemplateClient.UpgradeRequest(1, 2, "1.0.0", "1.1.0", render, render);
  }

  @Test
  void openUpgradeSendsBothRendersAndReadsThePullRequest() {
    server
        .expect(requestTo("http://provisioner.test/internal/github/upgrade"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("X-Internal-Token", "secret"))
        .andExpect(jsonPath("$.repositoryId").value(2))
        .andExpect(jsonPath("$.to.templateName").value("spring"))
        .andRespond(
            withSuccess(
                """
                {"upToDate":false,"number":5,"url":"https://github.com/a/b/pull/5","reused":false,
                 "branch":"devforge/update-1.1.0","changed":2,"conflicts":["pom.xml"],"kept":[]}
                """,
                MediaType.APPLICATION_JSON));

    var result = client.openUpgrade(upgrade());

    assertThat(result.number()).isEqualTo(5);
    assertThat(result.conflicts()).containsExactly("pom.xml");
    server.verify();
  }

  @Test
  void openUpgradeReportsAMissingRepositoryAsAConflict() {
    server
        .expect(requestTo("http://provisioner.test/internal/github/upgrade"))
        .andRespond(
            withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"message\":\"the repository no longer exists\"}"));

    assertThatThrownBy(() -> client.openUpgrade(upgrade()))
        .isInstanceOf(com.example.devforge.exception.ConflictException.class)
        .hasMessageContaining("no longer exists");
  }
}
