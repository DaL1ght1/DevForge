package com.example.devforge.service.implementation;

import com.example.devforge.client.ApplicationBlueprintResolver;
import com.example.devforge.client.ApplicationBlueprintResolver.ApplicationBlueprint;
import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.client.ProvisionerPreviewClient;
import com.example.devforge.client.ServiceBlueprintResolver;
import com.example.devforge.client.ServiceBlueprintResolver.Blueprint;
import com.example.devforge.config.preview.PreviewProperties;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.dto.ApplicationCreationDto;
import com.example.devforge.dto.PreviewFileResponse;
import com.example.devforge.dto.ServicePreviewResponse;
import com.example.devforge.dto.ServicePreviewResponse.PreviewFileEntry;
import com.example.devforge.ephemeral.EphemeralStore;
import com.example.devforge.exception.PreviewUnavailableException;
import com.example.devforge.exception.ResourceNotFoundException;
import com.example.devforge.preview.ExpiringCache;
import com.example.devforge.service.ServicePreviewService;
import com.example.devforge.template.TemplateAccess;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ServicePreviewServiceImplementation implements ServicePreviewService {

  record CachedPreview(
      UUID owner,
      String templateName,
      String templateVersion,
      ProvisionerClient.RenderResponse rendered) {}

  record SharedPreview(
      UUID owner,
      String templateName,
      String templateVersion,
      ProvisionerClient.RenderRequest request) {}

  private static final String SHARED_PREFIX = "preview:";

  private final ServiceBlueprintResolver blueprints;
  private final ApplicationBlueprintResolver applicationBlueprints;
  private final ProvisionerPreviewClient provisioner;
  private final JsonMapper jsonMapper;
  private final PreviewProperties props;
  private final ExpiringCache<String, CachedPreview> cache;
  private final Semaphore renderSlots;
  private final EphemeralStore shared;
  private final TemplateAccess templateAccess;

  @Autowired
  public ServicePreviewServiceImplementation(
      ServiceBlueprintResolver blueprints,
      ApplicationBlueprintResolver applicationBlueprints,
      ProvisionerPreviewClient provisioner,
      JsonMapper jsonMapper,
      PreviewProperties props,
      EphemeralStore shared,
      TemplateAccess templateAccess) {
    this(
        blueprints,
        applicationBlueprints,
        provisioner,
        jsonMapper,
        props,
        shared,
        templateAccess,
        Clock.systemUTC());
  }

  ServicePreviewServiceImplementation(
      ServiceBlueprintResolver blueprints,
      ApplicationBlueprintResolver applicationBlueprints,
      ProvisionerPreviewClient provisioner,
      JsonMapper jsonMapper,
      PreviewProperties props,
      EphemeralStore shared,
      TemplateAccess templateAccess,
      Clock clock) {
    this.shared = shared;
    this.templateAccess = templateAccess;
    this.blueprints = blueprints;
    this.applicationBlueprints = applicationBlueprints;
    this.provisioner = provisioner;
    this.jsonMapper = jsonMapper;
    this.props = props;
    this.cache = new ExpiringCache<>(props.ttl(), props.maxEntries(), clock);
    this.renderSlots = new Semaphore(props.maxConcurrent());
  }

  @Override
  @Transactional(readOnly = true)
  public ServicePreviewResponse preview(UUID keycloakId, AppServiceCreationDto dto) {
    Blueprint blueprint = blueprints.resolve(dto);
    templateAccess.requirePreviewable(blueprint.templateVersion(), keycloakId);
    return cachedPreview(
        keycloakId,
        blueprint.templateVersion().getTemplate().getName(),
        blueprint.templateVersion().getVersion(),
        blueprint.renderRequest());
  }

  @Override
  @Transactional(readOnly = true)
  public ServicePreviewResponse previewOwnService(UUID keycloakId, AppServiceCreationDto dto) {
    Blueprint blueprint = blueprints.resolve(dto);
    return cachedPreview(
        keycloakId,
        blueprint.templateVersion().getTemplate().getName(),
        blueprint.templateVersion().getVersion(),
        blueprint.renderRequest());
  }

  @Override
  @Transactional(readOnly = true)
  public ServicePreviewResponse previewApplication(UUID keycloakId, ApplicationCreationDto dto) {
    ApplicationBlueprint blueprint = applicationBlueprints.resolve(dto);
    blueprint
        .services()
        .forEach(
            s -> templateAccess.requirePreviewable(s.blueprint().templateVersion(), keycloakId));
    return cachedPreview(
        keycloakId,
        blueprint.name(),
        blueprint.services().size() + " services",
        blueprint.renderRequest());
  }

  private ServicePreviewResponse cachedPreview(
      UUID keycloakId,
      String templateName,
      String templateVersion,
      ProvisionerClient.RenderRequest request) {
    String previewId = previewId(keycloakId, request);
    CachedPreview preview = cache.get(previewId).orElse(null);
    com.example.devforge.observability.DevForgeMetrics.previewCache("preview", preview != null);
    if (preview == null) {
      preview = new CachedPreview(keycloakId, templateName, templateVersion, render(request));
      cache.put(previewId, preview);
      shared.put(
          SHARED_PREFIX + previewId,
          jsonMapper.writeValueAsString(
              new SharedPreview(keycloakId, templateName, templateVersion, request)),
          props.ttl());
    }
    return toResponse(previewId, preview);
  }

  private Optional<CachedPreview> renderedOnAnyInstance(String previewId) {
    Optional<CachedPreview> local = cache.get(previewId);
    com.example.devforge.observability.DevForgeMetrics.previewCache("file", local.isPresent());
    if (local.isPresent()) return local;
    return shared
        .get(SHARED_PREFIX + previewId)
        .map(json -> jsonMapper.readValue(json, SharedPreview.class))
        .map(
            meta -> {
              CachedPreview rendered =
                  new CachedPreview(
                      meta.owner(),
                      meta.templateName(),
                      meta.templateVersion(),
                      render(meta.request()));
              cache.put(previewId, rendered);
              return rendered;
            });
  }

  @Override
  public PreviewFileResponse file(UUID keycloakId, String previewId, String path) {
    CachedPreview preview =
        renderedOnAnyInstance(previewId)
            .filter(p -> p.owner().equals(keycloakId))
            .orElseThrow(() -> new ResourceNotFoundException("Preview expired, generate it again"));
    return preview.rendered().files().stream()
        .filter(f -> f.path().equals(path))
        .findFirst()
        .map(
            f ->
                new PreviewFileResponse(
                    f.path(), f.origin(), f.size(), f.binary(), f.omitted(), f.content()))
        .orElseThrow(() -> new ResourceNotFoundException("File not found in preview: " + path));
  }

  private ProvisionerClient.RenderResponse render(ProvisionerClient.RenderRequest request) {
    var sample = com.example.devforge.observability.DevForgeMetrics.startPreviewRender();
    boolean ok = false;
    try {
      ProvisionerClient.RenderResponse response = renderInSlot(request);
      ok = true;
      return response;
    } finally {
      com.example.devforge.observability.DevForgeMetrics.previewRendered(sample, ok);
    }
  }

  private ProvisionerClient.RenderResponse renderInSlot(ProvisionerClient.RenderRequest request) {
    boolean acquired;
    try {
      acquired = renderSlots.tryAcquire(props.queueTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new PreviewUnavailableException("Interrupted while waiting for a preview slot", e);
    }
    if (!acquired) {
      throw new PreviewUnavailableException("Too many previews in progress, try again shortly");
    }
    try {
      return provisioner.render(request);
    } finally {
      renderSlots.release();
    }
  }

  private String previewId(UUID keycloakId, ProvisionerClient.RenderRequest request) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      digest.update(keycloakId.toString().getBytes(StandardCharsets.UTF_8));
      digest.update((byte) 0);
      digest.update(jsonMapper.writeValueAsBytes(request));
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static ServicePreviewResponse toResponse(String previewId, CachedPreview preview) {
    ProvisionerClient.RenderResponse rendered = preview.rendered();
    return new ServicePreviewResponse(
        previewId,
        preview.templateName(),
        preview.templateVersion(),
        rendered.files().size(),
        rendered.totalBytes(),
        rendered.files().stream()
            .map(
                f ->
                    new PreviewFileEntry(
                        f.path(), f.origin(), f.size(), f.binary(), f.omitted(), f.sha256()))
            .toList());
  }
}
