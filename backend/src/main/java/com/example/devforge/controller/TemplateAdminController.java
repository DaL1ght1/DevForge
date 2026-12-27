package com.example.devforge.controller;

import com.example.devforge.dto.AppTemplateResponse;
import com.example.devforge.dto.TemplateReviewRequest;
import com.example.devforge.dto.TemplateSynchronizationResult;
import com.example.devforge.mapper.AppTemplateMapper;
import com.example.devforge.service.AppTemplateService;
import com.example.devforge.service.TemplateSynchronizer;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/templates")
public class TemplateAdminController {

  private final TemplateSynchronizer synchronizer;
  private final AppTemplateService templates;
  private final AppTemplateMapper mapper;

  @PostMapping("/sync")
  @PreAuthorize("hasRole('ADMIN')")
  public TemplateSynchronizationResult synchronize() {
    return synchronizer.synchronize();
  }

  @GetMapping("/review")
  @PreAuthorize("hasRole('ADMIN')")
  public Page<AppTemplateResponse> awaitingReview(@PageableDefault(size = 20) Pageable pageable) {
    return templates.listAwaitingReview(pageable).map(mapper::toResponse);
  }

  @PostMapping("/{id}/review")
  @PreAuthorize("hasRole('ADMIN')")
  public AppTemplateResponse review(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestBody @Valid TemplateReviewRequest request) {
    UUID admin = UUID.fromString(java.util.Objects.requireNonNull(jwt.getSubject()));
    return mapper.toResponse(templates.review(id, request.approve(), admin));
  }
}
