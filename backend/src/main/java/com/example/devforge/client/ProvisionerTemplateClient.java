package com.example.devforge.client;

import com.example.devforge.config.preview.PreviewProperties;
import com.example.devforge.exception.PreviewUnavailableException;
import com.example.devforge.exception.TemplateRejectedException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Template checks and GitHub downloads, which can take far longer than a preview render. */
@Slf4j
@Component
public class ProvisionerTemplateClient {

  static final Duration TIMEOUT = Duration.ofSeconds(100);

  public record FetchedTemplate(byte[] archive, String commitSha) {}

  private final RestClient restClient;
  private final String internalToken;

  @Autowired
  public ProvisionerTemplateClient(
      PreviewProperties props, @Value("${devforge.internal.api-token:}") String internalToken) {
    this(RestClient.builder().requestFactory(requestFactory()), props, internalToken);
  }

  ProvisionerTemplateClient(
      RestClient.Builder builder, PreviewProperties props, String internalToken) {
    this.restClient = builder.baseUrl(props.provisionerUrl()).build();
    this.internalToken = internalToken;
  }

  private static JdkClientHttpRequestFactory requestFactory() {
    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(TIMEOUT);
    return factory;
  }

  public TemplateValidationReport validate(byte[] archive, String folder) {
    requireToken("Template validation");
    try {
      TemplateValidationReport report =
          restClient
              .post()
              .uri(uri -> uri.path("/internal/validate").queryParam("folder", folder).build())
              .header("X-Internal-Token", internalToken)
              .contentType(MediaType.APPLICATION_OCTET_STREAM)
              .body(archive)
              .retrieve()
              .body(TemplateValidationReport.class);
      if (report == null) {
        throw new PreviewUnavailableException("Provisioner returned an empty validation report");
      }
      return report;
    } catch (HttpStatusCodeException e) {
      log.warn("Provisioner validation failed with {}", e.getStatusCode());
      throw new PreviewUnavailableException("Template validation is unavailable", e);
    } catch (RestClientException e) {
      log.warn("Provisioner validation unreachable: {}", e.getMessage());
      throw new PreviewUnavailableException("Template validation is unavailable", e);
    }
  }

  public FetchedTemplate fetchFromGithub(
      long installationId, String owner, String repo, String ref, String path) {
    requireToken("GitHub import");
    try {
      ResponseEntity<byte[]> response =
          restClient
              .post()
              .uri("/internal/github/template")
              .header("X-Internal-Token", internalToken)
              .contentType(MediaType.APPLICATION_JSON)
              .body(
                  Map.of(
                      "installationId", installationId,
                      "owner", owner,
                      "repo", repo,
                      "ref", ref == null ? "" : ref,
                      "path", path == null ? "" : path))
              .retrieve()
              .toEntity(byte[].class);
      byte[] body = response.getBody();
      if (body == null || body.length == 0) {
        throw new PreviewUnavailableException("Provisioner returned an empty archive");
      }
      return new FetchedTemplate(body, response.getHeaders().getFirst("X-Commit-Sha"));
    } catch (HttpStatusCodeException e) {
      int status = e.getStatusCode().value();
      if (status == 404 || status == 422) {
        throw new TemplateRejectedException(message(e));
      }
      log.warn("GitHub template download failed with {}", e.getStatusCode());
      throw new PreviewUnavailableException("Downloading from GitHub failed: " + message(e), e);
    } catch (RestClientException e) {
      log.warn("Provisioner unreachable for GitHub import: {}", e.getMessage());
      throw new PreviewUnavailableException("GitHub import is unavailable", e);
    }
  }

  private void requireToken(String what) {
    if (internalToken == null || internalToken.isBlank()) {
      throw new PreviewUnavailableException(what + " is not configured (INTERNAL_API_TOKEN)");
    }
  }

  private static String message(HttpStatusCodeException e) {
    String body = e.getResponseBodyAsString();
    int start = body.indexOf("\"message\":\"");
    if (start < 0) return e.getStatusText();
    int from = start + 11;
    int end = body.indexOf('"', from);
    return end > from ? body.substring(from, end) : e.getStatusText();
  }
}
