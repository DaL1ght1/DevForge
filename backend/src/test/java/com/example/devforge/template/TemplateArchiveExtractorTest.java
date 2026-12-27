package com.example.devforge.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TemplateArchiveExtractorTest {

  @TempDir Path temp;

  private final TemplateArchiveExtractor extractor = new TemplateArchiveExtractor();

  static byte[] zip(Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (var entry : entries.entrySet()) {
        zip.putNextEntry(new ZipEntry(entry.getKey()));
        zip.write(entry.getValue());
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  static Map<String, byte[]> files(String... pathsAndContents) {
    Map<String, byte[]> map = new LinkedHashMap<>();
    for (int i = 0; i < pathsAndContents.length; i += 2) {
      map.put(pathsAndContents[i], pathsAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
    }
    return map;
  }

  private Path extract(Map<String, byte[]> entries) throws IOException {
    return extractor.extract(new ByteArrayInputStream(zip(entries)), temp.resolve("out"));
  }

  @Test
  void acceptsTemplateYamlAtTheRoot() throws IOException {
    Path dir = extract(files("template.yaml", "name: x", "base/a.txt", "a"));

    assertThat(dir).isEqualTo(temp.resolve("out").toAbsolutePath().normalize());
    assertThat(dir.resolve("base/a.txt")).hasContent("a");
  }

  @Test
  void acceptsASingleTopLevelFolderAndIgnoresMacMetadata() throws IOException {
    Path dir =
        extract(
            files(
                "team/template.yaml", "name: x",
                "team/base/a.txt", "a",
                "__MACOSX/team/._a.txt", "junk"));

    assertThat(dir.getFileName().toString()).isEqualTo("team");
    assertThat(Files.exists(temp.resolve("out/__MACOSX"))).isFalse();
  }

  @Test
  void rejectsPathsThatEscapeTheTarget() {
    assertThatThrownBy(() -> extract(files("template.yaml", "x", "../evil.txt", "x")))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("unsafe path");
    assertThatThrownBy(() -> extract(files("/abs.txt", "x"))).hasMessageContaining("unsafe path");
    assertThatThrownBy(() -> extract(files("C:/win.txt", "x"))).hasMessageContaining("unsafe path");
    assertThat(Files.exists(temp.resolve("evil.txt"))).isFalse();
  }

  @Test
  void countsUnpackedBytesInsteadOfTrustingHeaders() {
    Map<String, byte[]> big = new LinkedHashMap<>();
    big.put("template.yaml", "x".getBytes(StandardCharsets.UTF_8));
    big.put("huge.bin", new byte[(int) TemplatePackager.MAX_BYTES + 1]);

    assertThatThrownBy(() -> extract(big)).hasMessageContaining("bytes once unpacked");
  }

  @Test
  void rejectsDuplicateEntries() throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("template.yaml"));
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry("a.txt"));
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry("b/../a.txt"));
      zip.closeEntry();
    }

    assertThatThrownBy(
            () -> extractor.extract(new ByteArrayInputStream(out.toByteArray()), temp.resolve("o")))
        .isInstanceOf(IOException.class);
  }

  @Test
  void needsAManifest() {
    assertThatThrownBy(() -> extract(files("a/template.yaml", "x", "b/c.txt", "x")))
        .hasMessageContaining("template.yaml must be");
    assertThatThrownBy(() -> extractor.extract(new ByteArrayInputStream(new byte[0]), temp))
        .hasMessageContaining("empty");
  }
}
