package com.example.devforge.upgrade;

import com.example.devforge.client.ProvisionerClient;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.dto.ServicePreviewResponse;
import com.example.devforge.dto.ServicePreviewResponse.PreviewFileEntry;
import com.example.devforge.entity.AppService;
import com.example.devforge.entity.ProvisioningAction;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import com.example.devforge.repository.OutboxEventRepository;
import com.example.devforge.repository.ProvisioningJobRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.service.AppServiceService;
import com.example.devforge.service.ServicePreviewService;
import com.example.devforge.template.TemplateSelectionResolver.ResolvedSelection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Compares what a service was generated from with what the template's current version would
 * generate for the same options. Both renders go through the cached preview pipeline, outside any
 * database transaction.
 */
@Service
@RequiredArgsConstructor
public class ServiceUpgrades {

  private final AppServiceService services;
  private final TemplateVersionRepository versions;
  private final ProvisioningJobRepository jobs;
  private final OutboxEventRepository outbox;
  private final ServicePreviewService previews;
  private final TransactionTemplate transactions;
  private final JsonMapper json;

  record Snapshot(
      String name,
      String description,
      TemplateVersion current,
      TemplateVersion latest,
      ResolvedSelection selection) {

    boolean available() {
      return latest != null
          && !latest.getId().equals(current.getId())
          && latest.getCreatedAt().isAfter(current.getCreatedAt());
    }
  }

  public UpgradeStatus status(UUID serviceId, UUID keycloakId, boolean admin) {
    Snapshot s = snapshot(serviceId, keycloakId, admin);
    return new UpgradeStatus(
        s.current().getId(),
        s.current().getVersion(),
        s.latest() == null ? null : s.latest().getId(),
        s.latest() == null ? null : s.latest().getVersion(),
        s.available(),
        s.selection() != null);
  }

  public UpgradeDiff diff(UUID serviceId, UUID keycloakId, boolean admin) {
    Snapshot s = snapshot(serviceId, keycloakId, admin);
    if (!s.available()) throw new ConflictException("This service is on the latest version");
    if (s.selection() == null) {
      throw new ConflictException(
          "DevForge does not know which options this service was created with");
    }
    ServicePreviewResponse from = previews.previewOwnService(keycloakId, dto(s, s.current()));
    ServicePreviewResponse to;
    try {
      to = previews.previewOwnService(keycloakId, dto(s, s.latest()));
    } catch (InvalidTemplateSelectionException e) {
      throw new ConflictException(
          "This service's options do not fit version "
              + s.latest().getVersion()
              + ": "
              + e.getMessage());
    }
    return compare(s, from, to);
  }

  static UpgradeDiff compare(Snapshot s, ServicePreviewResponse from, ServicePreviewResponse to) {
    Map<String, PreviewFileEntry> before = byPath(from.files());
    Map<String, PreviewFileEntry> after = byPath(to.files());
    List<UpgradeDiff.FileChange> changes = new ArrayList<>();
    int unchanged = 0;
    for (PreviewFileEntry f : after.values()) {
      PreviewFileEntry old = before.get(f.path());
      if (old == null) {
        changes.add(change(f, UpgradeDiff.Change.ADDED));
      } else if (old.sha256() == null || !old.sha256().equals(f.sha256())) {
        changes.add(change(f, UpgradeDiff.Change.MODIFIED));
      } else {
        unchanged++;
      }
    }
    for (PreviewFileEntry f : before.values()) {
      if (!after.containsKey(f.path())) changes.add(change(f, UpgradeDiff.Change.REMOVED));
    }
    changes.sort(Comparator.comparing(UpgradeDiff.FileChange::path));
    return new UpgradeDiff(
        s.current().getVersion(),
        s.latest().getVersion(),
        from.previewId(),
        to.previewId(),
        changes,
        unchanged);
  }

  private static UpgradeDiff.FileChange change(PreviewFileEntry f, UpgradeDiff.Change change) {
    return new UpgradeDiff.FileChange(f.path(), change, f.binary(), f.size());
  }

  private static Map<String, PreviewFileEntry> byPath(List<PreviewFileEntry> files) {
    return files.stream()
        .collect(Collectors.toMap(PreviewFileEntry::path, Function.identity(), (a, _) -> a));
  }

  private static AppServiceCreationDto dto(Snapshot s, TemplateVersion version) {
    return new AppServiceCreationDto(
        s.name(),
        s.description(),
        version.getId(),
        null,
        s.selection().variables(),
        s.selection().features());
  }

  private Snapshot snapshot(UUID serviceId, UUID keycloakId, boolean admin) {
    return transactions.execute(
        _ -> {
          AppService service = services.getService(serviceId, keycloakId, admin);
          TemplateVersion current = service.getTemplateVersion();
          TemplateVersion latest =
              versions
                  .findFirstByTemplateIdAndActiveTrue(current.getTemplate().getId())
                  .filter(v -> usableBy(v, service))
                  .orElse(null);
          if (latest != null) latest.getTemplate().getName();
          current.getTemplate().getName();
          return new Snapshot(
              service.getName(),
              service.getDescription(),
              current,
              latest,
              selection(service).orElse(null));
        });
  }

  private static boolean usableBy(TemplateVersion version, AppService service) {
    var template = version.getTemplate();
    return template.isShared()
        || template.getWorkspace().getId().equals(service.getWorkspace().getId());
  }

  private Optional<ResolvedSelection> selection(AppService service) {
    if (service.getSelection() != null) {
      return Optional.of(json.readValue(service.getSelection(), ResolvedSelection.class));
    }
    if (service.getApplication() != null) return Optional.empty();
    return jobs.findTopByServiceIdAndActionOrderByCreatedAtDesc(
            service.getId(), ProvisioningAction.PROVISION)
        .flatMap(job -> outbox.findFirstByJobIdOrderByCreatedAtDesc(job.getId()))
        .map(e -> json.readValue(e.getPayload(), ProvisionerClient.ProvisionRequest.class))
        .map(r -> new ResolvedSelection(r.variables(), r.features()));
  }
}
