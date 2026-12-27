package com.example.devforge.template;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Component;

/**
 * Unpacks an uploaded zip with the same limits as {@link TemplatePackager}. Sizes are counted while
 * reading, never trusted from the zip headers, and every entry must stay inside the target.
 */
@Component
public class TemplateArchiveExtractor {

  private static final int MAX_ENTRIES = TemplatePackager.MAX_FILES * 2;

  /** Returns the folder holding template.yaml: the zip root or its only top-level folder. */
  public Path extract(InputStream input, Path target) throws IOException {
    Path root = target.toAbsolutePath().normalize();
    Files.createDirectories(root);
    int entries = 0;
    int files = 0;
    long total = 0;
    byte[] buffer = new byte[16 * 1024];
    try (ZipInputStream zip = new ZipInputStream(input)) {
      ZipEntry entry;
      while ((entry = zip.getNextEntry()) != null) {
        if (++entries > MAX_ENTRIES) throw new IOException("the archive has too many entries");
        String name = entry.getName().replace('\\', '/');
        if (ignored(name)) continue;
        if (name.startsWith("/") || name.contains(":") || name.isBlank())
          throw new IOException("unsafe path in archive: " + name);
        Path out = root.resolve(name).normalize();
        if (!out.startsWith(root) || out.equals(root))
          throw new IOException("unsafe path in archive: " + name);
        if (entry.isDirectory()) {
          Files.createDirectories(out);
          continue;
        }
        if (++files > TemplatePackager.MAX_FILES)
          throw new IOException("more than " + TemplatePackager.MAX_FILES + " files");
        Files.createDirectories(out.getParent());
        try (OutputStream os = Files.newOutputStream(out, StandardOpenOption.CREATE_NEW)) {
          int read;
          while ((read = zip.read(buffer)) != -1) {
            total += read;
            if (total > TemplatePackager.MAX_BYTES)
              throw new IOException(
                  "more than " + TemplatePackager.MAX_BYTES + " bytes once unpacked");
            os.write(buffer, 0, read);
          }
        }
      }
    }
    if (files == 0) throw new IOException("the archive is empty or not a zip file");
    if (hasManifest(root)) return root;
    try (var children = Files.list(root)) {
      List<Path> all = children.toList();
      if (all.size() == 1
          && Files.isDirectory(all.getFirst(), LinkOption.NOFOLLOW_LINKS)
          && hasManifest(all.getFirst())) {
        return all.getFirst();
      }
    }
    throw new IOException("template.yaml must be at the top of the zip or inside its only folder");
  }

  private static boolean hasManifest(Path dir) {
    return Files.isRegularFile(dir.resolve("template.yaml"), LinkOption.NOFOLLOW_LINKS);
  }

  private static boolean ignored(String name) {
    return name.startsWith("__MACOSX/")
        || name.equals(".DS_Store")
        || name.endsWith("/.DS_Store")
        || name.endsWith("/Thumbs.db")
        || name.equals("Thumbs.db");
  }
}
