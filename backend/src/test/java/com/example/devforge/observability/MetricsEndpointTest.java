package com.example.devforge.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.devforge.TestcontainersConfiguration;
import com.example.devforge.config.keycloak.KeycloakAdminClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "management.server.port=0")
@Import(TestcontainersConfiguration.class)
@org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics
@ActiveProfiles("test")
class MetricsEndpointTest {

  @MockitoBean KeycloakAdminClient keycloakAdminClient;

  @LocalServerPort int serverPort;
  @LocalManagementPort int managementPort;

  @Autowired OperationalGauges gauges;

  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  @Test
  void prometheusScrapesTheManagementPortWithoutAToken() throws Exception {
    DevForgeMetrics.provisioningFinishedAfterCommit(
        "service", true, Instant.now().minusSeconds(12), Instant.now());
    DevForgeMetrics.previewCache("preview", false);
    gauges.sample();

    HttpResponse<String> scrape = get(managementPort, "/actuator/prometheus");

    assertThat(scrape.statusCode()).isEqualTo(200);
    assertThat(scrape.body())
        .contains("devforge_provisioning_duration_seconds_bucket")
        .contains("kind=\"service\"")
        .contains("devforge_preview_cache_total")
        .contains("devforge_outbox_pending")
        .contains("devforge_provisioning_active")
        .contains("devforge_github_rate_limit_remaining")
        .contains("application=\"devforge-backend\"");
  }

  @Test
  void metricsAreNotServedOnThePublicPort() throws Exception {
    assertThat(get(serverPort, "/api/v1/actuator/prometheus").statusCode()).isIn(401, 404);
  }

  private HttpResponse<String> get(int port, String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }
}
