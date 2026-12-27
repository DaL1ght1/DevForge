package com.example.devforge.template;

import com.example.devforge.dto.TemplateData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Reads one template folder into a validated, archived {@link TemplateData}. Built-in sync and user
 * imports both go through here so their rules cannot drift.
 */
@Component
@RequiredArgsConstructor
public class TemplatePackager {

  public static final int MAX_FILES = 2_000;
  public static final long MAX_BYTES = 20L << 20;

  private final TemplateManifestParser manifestParser;
  private final TemplateArchiver archiver;

  public TemplateData read(Path dir, Path root) throws IOException {
    Path realRoot = root.toRealPath();
    Path realDir = dir.toRealPath();
    if (!realDir.startsWith(realRoot) || Files.isSymbolicLink(dir))
      throw new IOException("unsafe template path");
    Path manifestPath = dir.resolve("template.yaml");
    if (!Files.isRegularFile(manifestPath, LinkOption.NOFOLLOW_LINKS)
        || Files.isSymbolicLink(manifestPath)) throw new IOException("missing template.yaml");
    String manifestText = Files.readString(manifestPath);
    TemplateManifest manifest;
    try {
      manifest = manifestParser.parse(manifestText);
    } catch (IllegalArgumentException e) {
      throw new IOException(e.getMessage(), e);
    }
    String stableKey = dir.getFileName().toString();
    if (manifest.name().length() > 20) throw new IOException("name is longer than 20 characters");
    if (stableKey.length() > 100)
      throw new IOException("folder name is longer than 100 characters");
    if (manifest.version().length() > 30)
      throw new IOException("version is longer than 30 characters");
    if (manifest.description() != null && manifest.description().length() > 300)
      throw new IOException("description is longer than 300 characters");
    if (manifest.schemaVersion() >= 2) validateLayout(realDir, manifest);
    String hash = hash(realDir, realRoot);
    TemplateArchiver.Archive archive = archiver.archive(realDir);
    return TemplateData.builder()
        .artifactDigest(archive.digest())
        .artifactData(archive.data())
        .name(manifest.name())
        .description(manifest.description())
        .logo(manifest.logo())
        .stableKey(stableKey)
        .version(manifest.version())
        .language(manifest.language())
        .framework(manifest.framework())
        .buildTool(manifest.buildTool())
        .manifest(manifestText)
        .hash(hash)
        .relativePath(root.relativize(dir).toString())
        .build();
  }

  private static void validateLayout(Path dir, TemplateManifest manifest) throws IOException {
    if (!Files.isDirectory(dir.resolve("base"), LinkOption.NOFOLLOW_LINKS))
      throw new IOException("schemaVersion 2 templates need a base/ directory");
    Path features = dir.resolve("features");
    if (!Files.isDirectory(features, LinkOption.NOFOLLOW_LINKS)) return;
    Set<String> optionIds = new HashSet<>();
    manifest.features().forEach(g -> g.options().forEach(o -> optionIds.add(o.id())));
    try (DirectoryStream<Path> overlays = Files.newDirectoryStream(features)) {
      for (Path overlay : overlays) {
        String name = overlay.getFileName().toString();
        if (!Files.isDirectory(overlay, LinkOption.NOFOLLOW_LINKS) || !optionIds.contains(name))
          throw new IOException("features/" + name + " does not match a feature option");
      }
    }
  }

  private static String hash(Path dir, Path root) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    List<Path> files;
    try (var stream = Files.walk(dir)) {
      List<Path> all = stream.sorted().toList();
      if (all.stream().anyMatch(Files::isSymbolicLink))
        throw new IOException("symbolic links are not allowed");
      files = all.stream().filter(Files::isRegularFile).toList();
    }
    if (files.size() > MAX_FILES)
      throw new IOException(files.size() + " files, the limit is " + MAX_FILES);
    long total = 0;
    for (Path file : files) total += Files.size(file);
    if (total > MAX_BYTES) throw new IOException(total + " bytes, the limit is " + MAX_BYTES);
    Path realDir = dir.toRealPath();
    for (Path file : files) {
      Path real = file.toRealPath();
      if (!real.startsWith(root) || !real.startsWith(realDir)) throw new IOException("unsafe file");
      digest.update(
          root.relativize(file).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
      digest.update((byte) 0);
      digest.update(Files.readAllBytes(file));
    }
    return HexFormat.of().formatHex(digest.digest());
  }
}
