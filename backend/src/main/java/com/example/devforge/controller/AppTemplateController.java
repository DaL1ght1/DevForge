package com.example.devforge.controller;

import com.example.devforge.dto.AppTemplateResponse;
import com.example.devforge.dto.TemplateFilter;
import com.example.devforge.dto.TemplateOptionsResponse;
import com.example.devforge.dto.TemplateScope;
import com.example.devforge.dto.TemplateVersionResponse;
import com.example.devforge.dto.TemplateVisibilityRequest;
import com.example.devforge.entity.BuildTool;
import com.example.devforge.entity.TemplateFramework;
import com.example.devforge.entity.TemplateLanguage;
import com.example.devforge.mapper.AppTemplateMapper;
import com.example.devforge.service.AppTemplateService;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequiredArgsConstructor
@RequestMapping("/templates")
public class AppTemplateController {

  private final AppTemplateService appTemplateService;
  private final AppTemplateMapper appTemplateMapper;

  @GetMapping("/{id}")
  public AppTemplateResponse getTemplateById(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return appTemplateMapper.toResponse(appTemplateService.getTemplate(id, keycloakId(jwt)));
  }

  @GetMapping("/{id}/options")
  public ResponseEntity<TemplateOptionsResponse> getTemplateOptions(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, WebRequest request) {
    TemplateOptionsResponse options = appTemplateService.getOptions(id, keycloakId(jwt));
    String etag = '"' + options.contentHash() + '"';
    if (options.contentHash() != null && request.checkNotModified(etag)) return null;
    return ResponseEntity.ok()
        .eTag(etag)
        .cacheControl(CacheControl.maxAge(Duration.ofMinutes(1)).cachePrivate())
        .body(options);
  }

  @GetMapping
  public Page<AppTemplateResponse> getAllTemplates(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(required = false) UUID workspaceId,
      @RequestParam(defaultValue = "ALL") TemplateScope scope,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "10") int size) {
    return appTemplateService
        .listTemplates(
            keycloakId(jwt), workspaceId, scope, PageRequest.of(page, Math.min(size, 100)))
        .map(appTemplateMapper::toResponse);
  }

  @GetMapping("/{id}/versions")
  public List<TemplateVersionResponse> getVersions(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
    return appTemplateService.listVersions(id, keycloakId(jwt)).stream()
        .map(appTemplateMapper::toResponse)
        .toList();
  }

  @PostMapping("/{id}/versions/{versionId}/publish")
  public TemplateVersionResponse publish(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID versionId) {
    return appTemplateMapper.toResponse(appTemplateService.publish(id, versionId, keycloakId(jwt)));
  }

  @PostMapping("/{id}/versions/{versionId}/deprecate")
  public TemplateVersionResponse deprecate(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID versionId) {
    return appTemplateMapper.toResponse(
        appTemplateService.deprecate(id, versionId, keycloakId(jwt)));
  }

  @PutMapping("/{id}/visibility")
  public AppTemplateResponse setVisibility(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable UUID id,
      @RequestBody @Valid TemplateVisibilityRequest request) {
    return appTemplateMapper.toResponse(
        appTemplateService.requestVisibility(id, request.visibility(), keycloakId(jwt)));
  }

  private static UUID keycloakId(Jwt jwt) {
    return UUID.fromString(Objects.requireNonNull(jwt.getSubject()));
  }

  @GetMapping("/by-languages/{language}")
  public Page<AppTemplateResponse> getTemplatesByLanguages(
      @PathVariable TemplateLanguage language, @PageableDefault Pageable pageable) {
    return appTemplateService
        .getTemplatesByLanguages(language, pageable)
        .map(appTemplateMapper::toResponse);
  }

  @GetMapping("/by-framework/{framework}")
  public Page<AppTemplateResponse> getTemplatesByFramework(
      @PathVariable TemplateFramework framework, @PageableDefault Pageable pageable) {
    return appTemplateService
        .getTemplatesByFramework(framework, pageable)
        .map(appTemplateMapper::toResponse);
  }

  @RequestMapping(
      value = "/filter",
      method = {RequestMethod.GET, RequestMethod.POST})
  public Page<AppTemplateResponse> getTemplatesByFilter(
      @RequestBody(required = false) TemplateFilter templateFilter,
      @RequestParam(required = false) TemplateFramework framework,
      @RequestParam(required = false) BuildTool buildTool,
      @PageableDefault Pageable pageable) {
    TemplateFilter effectiveFilter =
        templateFilter != null ? templateFilter : new TemplateFilter(framework, buildTool);
    return appTemplateService
        .getTemplatesByFilter(effectiveFilter, pageable)
        .map(appTemplateMapper::toResponse);
  }
}
