package com.example.devforge.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import tools.jackson.databind.json.JsonMapper;

class RateLimitFilterTest {

  private final RateLimitProperties props =
      new RateLimitProperties(
          true,
          new RateLimitProperties.Rule(2, Duration.ofMinutes(1)),
          new RateLimitProperties.Rule(1, Duration.ofHours(1)),
          new RateLimitProperties.Rule(3, Duration.ofMinutes(1)));
  private final RateLimitFilter filter =
      new RateLimitFilter(new MemoryRateLimiter(), props, JsonMapper.builder().build());

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  private MockHttpServletResponse call(String method, String path, String ip) throws Exception {
    MockHttpServletRequest req = new MockHttpServletRequest(method, "/api/v1" + path);
    req.setContextPath("/api/v1");
    req.setRemoteAddr(ip);
    MockHttpServletResponse res = new MockHttpServletResponse();
    filter.doFilter(req, res, new MockFilterChain());
    return res;
  }

  private void signIn(String subject) {
    Jwt jwt =
        Jwt.withTokenValue("t")
            .header("alg", "none")
            .claims(c -> c.putAll(Map.of("sub", subject)))
            .build();
    SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
  }

  @Test
  void loginIsLimitedPerClientIp() throws Exception {
    assertThat(call("POST", "/auth/login", "10.0.0.1").getStatus()).isEqualTo(200);
    assertThat(call("POST", "/auth/login", "10.0.0.1").getStatus()).isEqualTo(200);

    MockHttpServletResponse blocked = call("POST", "/auth/login", "10.0.0.1");
    assertThat(blocked.getStatus()).isEqualTo(429);
    assertThat(blocked.getHeader("Retry-After")).isNotBlank();
    assertThat(blocked.getContentAsString()).contains("Too many requests");

    assertThat(call("POST", "/auth/login", "10.0.0.2").getStatus()).isEqualTo(200);
  }

  @Test
  void creationIsLimitedPerUserNotPerIp() throws Exception {
    signIn("alice");
    assertThat(call("POST", "/services", "10.0.0.1").getStatus()).isEqualTo(200);
    assertThat(call("POST", "/applications", "10.0.0.2").getStatus()).isEqualTo(429);
    assertThat(call("POST", "/services/123/retry", "10.0.0.3").getStatus()).isEqualTo(429);

    signIn("bob");
    assertThat(call("POST", "/services", "10.0.0.1").getStatus()).isEqualTo(200);
  }

  @Test
  void previewHasItsOwnBudget() throws Exception {
    signIn("alice");
    assertThat(call("POST", "/services", "ip").getStatus()).isEqualTo(200);
    for (int i = 0; i < 3; i++) {
      assertThat(call("POST", "/services/preview", "ip").getStatus()).isEqualTo(200);
    }
    MockHttpServletResponse blocked = call("POST", "/applications/preview", "ip");
    assertThat(blocked.getStatus()).isEqualTo(429);
    assertThat(blocked.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
  }

  @Test
  void otherEndpointsAreNotLimited() throws Exception {
    signIn("alice");
    for (int i = 0; i < 10; i++) {
      MockHttpServletResponse res = call("GET", "/services", "ip");
      assertThat(res.getStatus()).isEqualTo(200);
      assertThat(res.getHeader("X-RateLimit-Limit")).isNull();
    }
  }

  @Test
  void disabledFilterLetsEverythingThrough() throws Exception {
    RateLimitFilter disabled =
        new RateLimitFilter(
            new MemoryRateLimiter(),
            new RateLimitProperties(false, null, null, null),
            JsonMapper.builder().build());
    for (int i = 0; i < 30; i++) {
      MockHttpServletRequest req = new MockHttpServletRequest("POST", "/auth/login");
      MockHttpServletResponse res = new MockHttpServletResponse();
      disabled.doFilter(req, res, new MockFilterChain());
      assertThat(res.getStatus()).isEqualTo(200);
    }
  }
}
