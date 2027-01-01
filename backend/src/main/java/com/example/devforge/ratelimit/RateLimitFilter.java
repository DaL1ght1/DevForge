package com.example.devforge.ratelimit;

import com.example.devforge.exception.ApiErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Limits endpoints that are expensive (template renders), create real GitHub repositories, or are
 * targets for credential guessing. Signed-in callers are limited per user, others per client IP.
 */
public class RateLimitFilter extends OncePerRequestFilter {

  private enum Scope {
    USER,
    IP
  }

  private record Policy(String name, String method, List<String> paths, Scope scope) {}

  private static final List<Policy> POLICIES =
      List.of(
          new Policy(
              "preview", "POST", List.of("/services/preview", "/applications/preview"), Scope.USER),
          new Policy("preview", "GET", List.of("/services/*/upgrade/diff"), Scope.USER),
          new Policy(
              "create",
              "POST",
              List.of(
                  "/services",
                  "/applications",
                  "/services/*/retry",
                  "/services/*/upgrade/pull-request",
                  "/workspaces/*/notifications/test",
                  "/workspaces/*/templates/upload",
                  "/workspaces/*/templates/import"),
              Scope.USER),
          new Policy(
              "auth",
              "POST",
              List.of(
                  "/auth/login",
                  "/users/register",
                  "/auth/oauth2/ticket",
                  "/auth/oauth2/signup/complete"),
              Scope.IP),
          new Policy("auth", "GET", List.of("/auth/oauth2/authorize/*"), Scope.IP));

  private final RateLimiter limiter;
  private final RateLimitProperties props;
  private final JsonMapper jsonMapper;
  private final AntPathMatcher matcher = new AntPathMatcher();

  public RateLimitFilter(RateLimiter limiter, RateLimitProperties props, JsonMapper jsonMapper) {
    this.limiter = limiter;
    this.props = props;
    this.jsonMapper = jsonMapper;
  }

  @Override
  protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
    return !props.enabled();
  }

  @Override
  protected void doFilterInternal(
      @NonNull HttpServletRequest req, @NonNull HttpServletResponse res, @NonNull FilterChain chain)
      throws ServletException, IOException {
    Optional<Policy> policy = match(req);
    if (policy.isEmpty()) {
      chain.doFilter(req, res);
      return;
    }
    RateLimitProperties.Rule rule = rule(policy.get().name());
    String key = policy.get().name() + ":" + subject(req, policy.get().scope());
    RateLimiter.Decision decision = limiter.acquire(key, rule.limit(), rule.window());
    res.setHeader("X-RateLimit-Limit", String.valueOf(rule.limit()));
    res.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
    if (decision.allowed()) {
      chain.doFilter(req, res);
      return;
    }
    res.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    res.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
    jsonMapper.writeValue(
        res.getOutputStream(),
        new ApiErrorResponse(
            HttpStatus.TOO_MANY_REQUESTS.value(),
            "Too Many Requests",
            "Too many requests. Try again in " + describe(decision.retryAfterSeconds()) + ".",
            req.getRequestURI()));
  }

  private Optional<Policy> match(HttpServletRequest req) {
    String path = req.getRequestURI().substring(req.getContextPath().length());
    return POLICIES.stream()
        .filter(p -> p.method().equals(req.getMethod()))
        .filter(p -> p.paths().stream().anyMatch(pattern -> matcher.match(pattern, path)))
        .findFirst();
  }

  private RateLimitProperties.Rule rule(String name) {
    return switch (name) {
      case "preview" -> props.preview();
      case "create" -> props.create();
      default -> props.auth();
    };
  }

  private static String subject(HttpServletRequest req, Scope scope) {
    if (scope == Scope.USER) {
      Authentication auth = SecurityContextHolder.getContext().getAuthentication();
      if (auth instanceof JwtAuthenticationToken jwt) {
        return "user:" + jwt.getToken().getSubject();
      }
    }
    return "ip:" + req.getRemoteAddr();
  }

  private static String describe(long seconds) {
    if (seconds < 60) return seconds + (seconds == 1 ? " second" : " seconds");
    long minutes = (seconds + 59) / 60;
    return minutes + (minutes == 1 ? " minute" : " minutes");
  }
}
