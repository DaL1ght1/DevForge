package com.example.devforge.observability;

import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

/**
 * Remembers the port the separate management server listens on, so security can let Prometheus
 * scrape it without a token. The public port never matches.
 */
@Component
public class ManagementPort implements ApplicationListener<WebServerInitializedEvent> {

  private final AtomicInteger port = new AtomicInteger(-1);

  @Override
  public void onApplicationEvent(WebServerInitializedEvent event) {
    if ("management".equals(event.getApplicationContext().getServerNamespace())) {
      port.set(event.getWebServer().getPort());
    }
  }

  public boolean matches(HttpServletRequest request) {
    int current = port.get();
    return current > 0 && request.getLocalPort() == current;
  }
}
