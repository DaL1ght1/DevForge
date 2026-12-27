package com.example.devforge.service.implementation;

import com.example.devforge.audit.AuditAction;
import com.example.devforge.audit.AuditLog;
import com.example.devforge.audit.AuditLog.Target;
import com.example.devforge.audit.AuditResource;
import com.example.devforge.client.ProvisionerTemplateClient;
import com.example.devforge.client.TemplateValidationReport;
import com.example.devforge.dto.TemplateData;
import com.example.devforge.entity.AppTemplate;
import com.example.devforge.entity.TemplateSourceType;
import com.example.devforge.entity.TemplateVersion;
import com.example.devforge.entity.TemplateVersionStatus;
import com.example.devforge.entity.TemplateVisibility;
import com.example.devforge.entity.User;
import com.example.devforge.entity.Workspace;
import com.example.devforge.entity.WorkspaceRole;
import com.example.devforge.exception.ConflictException;
import com.example.devforge.exception.InvalidTemplateManifestException;
import com.example.devforge.exception.TemplateRejectedException;
import com.example.devforge.exception.UserNotFoundException;
import com.example.devforge.repository.AppTemplateRepository;
import com.example.devforge.repository.TemplateVersionRepository;
import com.example.devforge.repository.UserRepository;
import com.example.devforge.service.TemplateImportService;
import com.example.devforge.service.WorkspaceService;
import com.example.devforge.template.TemplateArchiveExtractor;
import com.example.devforge.template.TemplateArtifacts;
import com.example.devforge.template.TemplateManifest;
import com.example.devforge.template.TemplateManifestParser;
import com.example.devforge.template.TemplatePackager;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns an uploaded zip into a draft version: unpack with limits, run the same checks as built-in
 * sync, then the provisioner's static validation and test renders, and only then store anything.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TemplateImportServiceImplementation implements TemplateImportService {

  private final WorkspaceService workspaces;
  private final UserRepository users;
  private final TemplateArchiveExtractor extractor;
  private final TemplateManifestParser manifestParser;
  private final TemplatePackager packager;
  private final ProvisionerTemplateClient provisioner;
  private final TemplateArtifacts artifacts;
  private final AppTemplateRepository templates;
  private final TemplateVersionRepository versions;
  private final TransactionTemplate transactions;
  private final AuditLog audit;

  @Override
  public ImportResult upload(UUID workspaceId, UUID keycloakId, InputStream archive) {
    Workspace workspace =
        workspaces.requireRole(workspaceId, keycloakId, WorkspaceRole.ADMIN).getWorkspace();
    User user =
        users
            .findByKeycloakId(keycloakId)
            .orElseThrow(() -> new UserNotFoundException("User not found: " + keycloakId));
    return importArchive(workspace, user, archive, Source.UPLOAD);
  }

  @Override
  public ImportResult importArchive(
      Workspace workspace, User user, InputStream archive, Source source) {
    Path work = null;
    try {
      work = Files.createTempDirectory("devforge-template-");
      TemplateData data = pack(archive, work);
      TemplateValidationReport report = provisioner.validate(data.artifactData(), data.stableKey());
      if (!report.errors().isEmpty()) {
        throw new TemplateRejectedException(
            report.errors().size() + " problem(s) found in the template", report.errors());
      }
      ImportResult result =
          transactions.execute(_ -> store(workspace, user, data, report.warnings(), source));
      log.info(
          "Template {} {} imported to workspace {} from {} (unchanged: {})",
          data.stableKey(),
          data.version(),
          workspace.getId(),
          source.type(),
          result.unchanged());
      return result;
    } catch (IOException e) {
      throw new TemplateRejectedException(e.getMessage());
    } finally {
      deleteQuietly(work);
    }
  }

  private TemplateData pack(InputStream archive, Path work) throws IOException {
    Path extracted = extractor.extract(archive, work.resolve("extract"));
    TemplateManifest manifest;
    try {
      manifest = manifestParser.parse(Files.readString(extracted.resolve("template.yaml")));
    } catch (InvalidTemplateManifestException e) {
      throw new TemplateRejectedException("template.yaml: " + e.getMessage());
    }
    String key = manifest.stableKey() != null ? manifest.stableKey() : slug(manifest.name());
    Path packages = Files.createDirectories(work.resolve("package"));
    Path dir = Files.move(extracted, packages.resolve(key));
    return packager.read(dir, packages);
  }

  private ImportResult store(
      Workspace workspace,
      User user,
      TemplateData data,
      List<TemplateValidationReport.Issue> warnings,
      Source source) {
    Optional<AppTemplate> existing =
        templates.findByWorkspaceIdAndStableKey(workspace.getId(), data.stableKey());
    if (existing.isEmpty()
        && templates.existsByWorkspaceIdAndNameAndStableKeyNot(
            workspace.getId(), data.name(), data.stableKey())) {
      throw new ConflictException(
          "Another template in this workspace is already named " + data.name());
    }
    AppTemplate template =
        existing.orElseGet(
            () ->
                templates.save(
                    AppTemplate.builder()
                        .stableKey(data.stableKey())
                        .name(data.name())
                        .description(data.description())
                        .logo(data.logo())
                        .language(data.language())
                        .framework(data.framework())
                        .buildTool(data.buildTool())
                        .workspace(workspace)
                        .visibility(TemplateVisibility.PRIVATE)
                        .sourceType(source.type())
                        .sourceRepo(source.repository())
                        .sourceRef(source.ref())
                        .sourcePath(source.path())
                        .createdBy(user)
                        .build()));
    if (existing.isPresent() && source.type() == TemplateSourceType.GITHUB) {
      template.setSourceType(TemplateSourceType.GITHUB);
      template.setSourceRepo(source.repository());
      template.setSourceRef(source.ref());
      template.setSourcePath(source.path());
    }
    Optional<TemplateVersion> same =
        versions.findByTemplateIdAndContentHash(template.getId(), data.hash());
    if (same.isPresent()) return new ImportResult(same.get(), false, true, warnings);
    if (versions.findByTemplateIdAndVersion(template.getId(), data.version()).isPresent()) {
      throw new ConflictException(
          "Version "
              + data.version()
              + " of "
              + data.name()
              + " already exists with different content; bump version in template.yaml");
    }
    artifacts.save(data);
    TemplateVersion version =
        versions.save(
            TemplateVersion.builder()
                .template(template)
                .version(data.version())
                .sourcePath(data.relativePath())
                .contentHash(data.hash())
                .manifest(data.manifest())
                .artifactReference(data.relativePath())
                .artifactDigest(data.artifactDigest())
                .status(TemplateVersionStatus.DRAFT)
                .active(false)
                .createdBy(user)
                .build());
    java.util.Map<String, Object> details = new java.util.LinkedHashMap<>();
    details.put("version", data.version());
    if (source.repository() != null) details.put("repository", source.repository());
    if (source.ref() != null) details.put("ref", source.ref());
    if (source.path() != null) details.put("path", source.path());
    audit.record(
        workspace,
        user,
        source.type() == TemplateSourceType.GITHUB
            ? AuditAction.TEMPLATE_IMPORTED
            : AuditAction.TEMPLATE_UPLOADED,
        new Target(AuditResource.TEMPLATE, template.getId(), template.getName()),
        details);
    return new ImportResult(version, existing.isEmpty(), false, warnings);
  }

  static String slug(String name) {
    String slug =
        name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
    if (slug.isEmpty()) return "template";
    return slug.length() > 100 ? slug.substring(0, 100) : slug;
  }

  private static void deleteQuietly(Path dir) {
    if (dir == null) return;
    try (Stream<Path> paths = Files.walk(dir)) {
      paths
          .sorted(Comparator.reverseOrder())
          .forEach(
              p -> {
                try {
                  Files.deleteIfExists(p);
                } catch (IOException e) {
                  throw new UncheckedIOException(e);
                }
              });
    } catch (IOException | UncheckedIOException e) {
      log.warn("Could not delete temporary template folder {}: {}", dir, e.getMessage());
    }
  }
}
