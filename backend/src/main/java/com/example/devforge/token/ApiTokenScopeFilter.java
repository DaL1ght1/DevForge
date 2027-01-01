package com.example.devforge.token;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/** Lets an access token reach only the routes its scopes cover. Anything not listed is refused. */
public class ApiTokenScopeFilter extends OncePerRequestFilter {

  private static final Pattern SERVICES =
      Pattern.compile("^/(services|applications|deployments)(/.*)?$");
  private static final Pattern TEMPLATES =
      Pattern.compile("^/(templates|workspaces/[^/]+/templates)(/.*)?$");
  private static final Pattern WORKSPACE = Pattern.compile("^/workspaces(/[^/]+)?$");

  @Override
  protected void doFilterInternal(
      @NonNull HttpServletRequest req, @NonNull HttpServletResponse res, @NonNull FilterChain chain)
      throws ServletException, IOException {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (!(auth instanceof JwtAuthenticationToken jwt)
        || jwt.getToken().getClaimAsString(ApiTokenDecoder.TOKEN_CLAIM) == null) {
      chain.doFilter(req, res);
      return;
    }
    String scopes = jwt.getToken().getClaimAsString("scope");
    Set<String> granted =
        Set.copyOf(Arrays.asList(scopes == null ? new String[0] : scopes.split(" ")));
    String path = req.getRequestURI().substring(req.getContextPath().length());
    if (allowed(req.getMethod(), path, granted)) {
      chain.doFilter(req, res);
      return;
    }
    res.setStatus(HttpServletResponse.SC_FORBIDDEN);
    res.setContentType("application/json");
    res.getWriter()
        .write(
            "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"This access token cannot call "
                + req.getMethod()
                + " "
                + path.replace("\"", "")
                + ". Check its scopes.\"}");
  }

  static boolean allowed(String method, String path, Set<String> granted) {
    boolean read = "GET".equals(method) || "HEAD".equals(method);
    if (read && WORKSPACE.matcher(path).matches()) return true;
    if ("POST".equals(method) && "/users/current".equals(path)) return true;
    if (SERVICES.matcher(path).matches()) {
      return granted.contains(read ? "services:read" : "services:write");
    }
    if (TEMPLATES.matcher(path).matches()) {
      return granted.contains(read ? "templates:read" : "templates:write");
    }
    return false;
  }
}
