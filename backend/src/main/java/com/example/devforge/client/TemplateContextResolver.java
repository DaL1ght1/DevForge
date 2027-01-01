package com.example.devforge.client;

import com.example.devforge.client.model.TemplateContext;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class TemplateContextResolver {

  public static final String BASE_PACKAGE_VARIABLE = "BASE_PACKAGE";
  public static final String DEFAULT_BASE_PACKAGE = "com.devforge";
  private static final Pattern PACKAGE = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$");
  private static final int MAX_BASE_PACKAGE = 100;
  private static final Set<String> JAVA_KEYWORDS =
      Set.of(
          "abstract",
          "assert",
          "boolean",
          "break",
          "byte",
          "case",
          "catch",
          "char",
          "class",
          "const",
          "continue",
          "default",
          "do",
          "double",
          "else",
          "enum",
          "extends",
          "final",
          "finally",
          "float",
          "for",
          "goto",
          "if",
          "implements",
          "import",
          "instanceof",
          "int",
          "interface",
          "long",
          "native",
          "new",
          "package",
          "private",
          "protected",
          "public",
          "return",
          "short",
          "static",
          "strictfp",
          "super",
          "switch",
          "synchronized",
          "this",
          "throw",
          "throws",
          "transient",
          "try",
          "void",
          "volatile",
          "while",
          "true",
          "false",
          "null",
          "_");

  public TemplateContext resolve(AppServiceCreationDto dto) {
    return resolve(dto, Map.of());
  }

  /** Builds the names; a template's BASE_PACKAGE variable replaces the default base package. */
  public TemplateContext resolve(AppServiceCreationDto dto, Map<String, String> variables) {
    String basePackage = basePackage(variables);
    String serviceName = dto.name().trim().toLowerCase();
    String className = toPascalCase(serviceName);

    String sanitizedPkg = serviceName.replaceAll("[^a-zA-Z0-9]", "");
    if (sanitizedPkg.isBlank()) {
      sanitizedPkg = "service";
    }
    if (Character.isDigit(sanitizedPkg.charAt(0)) || JAVA_KEYWORDS.contains(sanitizedPkg)) {
      sanitizedPkg = "service" + sanitizedPkg;
    }
    String packageName = basePackage + "." + sanitizedPkg;
    String packagePath = packageName.replace('.', '/');

    return new TemplateContext(serviceName, className, packageName, packagePath, dto.description());
  }

  /** Returns why a base package is unusable, or null when it is a valid Java package. */
  public static String basePackageProblem(String value) {
    if (value == null || value.isBlank()) return "must not be empty";
    if (value.length() > MAX_BASE_PACKAGE) {
      return "must be at most " + MAX_BASE_PACKAGE + " characters";
    }
    if (!PACKAGE.matcher(value).matches()) {
      return "must be lowercase segments separated by dots, like com.acme";
    }
    for (String segment : value.split("\\.")) {
      if (JAVA_KEYWORDS.contains(segment)) return "cannot contain the Java keyword " + segment;
    }
    return null;
  }

  private static String basePackage(Map<String, String> variables) {
    String value = variables == null ? null : variables.get(BASE_PACKAGE_VARIABLE);
    if (value == null) return DEFAULT_BASE_PACKAGE;
    String problem = basePackageProblem(value);
    if (problem != null) {
      throw new InvalidTemplateSelectionException("Base package " + problem);
    }
    return value;
  }

  private String toPascalCase(String input) {
    if (input == null || input.isBlank()) {
      return "Application";
    }
    String result =
        Arrays.stream(input.split("[-_\\s]+"))
            .filter(part -> !part.isBlank())
            .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1).toLowerCase())
            .collect(Collectors.joining());
    if (result.isBlank()
        || Character.isDigit(result.charAt(0))
        || JAVA_KEYWORDS.contains(result.toLowerCase())) {
      return "App" + result;
    }
    return result;
  }
}
