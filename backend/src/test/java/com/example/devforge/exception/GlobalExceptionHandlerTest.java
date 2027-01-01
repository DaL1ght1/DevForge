package com.example.devforge.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @RestController
  static class KnownController {
    @GetMapping("/api/v1/known")
    String known() {
      return "ok";
    }
  }

  @Test
  void unknownPathReturns404WithApiErrorBody() throws Exception {
    MockMvc mockMvc =
        MockMvcBuilders.standaloneSetup(new KnownController()).setControllerAdvice(handler).build();

    mockMvc
        .perform(get("/api/v1/does-not-exist"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.error").value("Resource Not Found"))
        .andExpect(jsonPath("$.path").value("/api/v1/does-not-exist"));
  }

  @Test
  void noResourceFoundMapsTo404() {
    HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
    Mockito.when(request.getRequestURI()).thenReturn("/api/v1/does-not-exist");

    ResponseEntity<ApiErrorResponse> response =
        handler.handleUnknownRoute(
            new NoResourceFoundException(HttpMethod.GET, "api/v1/does-not-exist", "static/"),
            request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().status()).isEqualTo(404);
    assertThat(response.getBody().path()).isEqualTo("/api/v1/does-not-exist");
  }

  @Test
  void noHandlerFoundMapsTo404() {
    HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
    Mockito.when(request.getRequestURI()).thenReturn("/api/v1/does-not-exist");

    ResponseEntity<ApiErrorResponse> response =
        handler.handleUnknownRoute(
            new NoHandlerFoundException("GET", "/api/v1/does-not-exist", null), request);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().status()).isEqualTo(404);
    assertThat(response.getBody().path()).isEqualTo("/api/v1/does-not-exist");
  }
}
