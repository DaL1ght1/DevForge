package com.example.devforge.notification;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Posts to Slack incoming webhooks, off the request thread and with a bounded concurrency. */
@Slf4j
@Component
public class SlackClient {

  static final Pattern WEBHOOK =
      Pattern.compile("^https://hooks\\.slack\\.com/services/[A-Za-z0-9_/-]{10,200}$");

  private final RestClient http;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  private final Semaphore inFlight = new Semaphore(8);

  public SlackClient() {
    this(RestClient.builder().requestFactory(requestFactory()).build());
  }

  SlackClient(RestClient http) {
    this.http = http;
  }

  private static JdkClientHttpRequestFactory requestFactory() {
    HttpClient client =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
    factory.setReadTimeout(Duration.ofSeconds(5));
    return factory;
  }

  public static boolean isWebhook(String url) {
    return url != null && WEBHOOK.matcher(url).matches();
  }

  /** Sends now and reports whether Slack accepted the message. */
  public boolean send(String webhook, String text) {
    if (!isWebhook(webhook)) return false;
    try {
      http.post()
          .uri(webhook)
          .contentType(MediaType.APPLICATION_JSON)
          .body(Map.of("text", text))
          .retrieve()
          .toBodilessEntity();
      return true;
    } catch (RestClientException e) {
      log.warn("Slack webhook failed: {}", e.getMessage());
      return false;
    }
  }

  public void sendLater(String webhook, String text) {
    if (!inFlight.tryAcquire()) {
      log.warn("Dropping a Slack notification: too many in flight");
      return;
    }
    executor.execute(
        () -> {
          try {
            send(webhook, text);
          } finally {
            inFlight.release();
          }
        });
  }
}
