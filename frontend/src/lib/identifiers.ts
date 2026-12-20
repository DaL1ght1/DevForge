const KNOWN: Record<string, string> = {
  NEXT_JS: "Next.js",
  SPRING_BOOT: "Spring Boot",
  GO_MODULES: "Go modules",
  TYPESCRIPT: "TypeScript",
  JAVASCRIPT: "JavaScript",
  FASTAPI: "FastAPI",
  NESTJS: "NestJS",
  ASP_NET_CORE: "ASP.NET Core",
  DOTNET: ".NET",
  CSHARP: "C#",
  C_SHARP: "C#",
  PHP: "PHP",
  DOTNET_CLI: ".NET CLI",
  NPM: "npm",
  PIP: "pip",
  KTOR: "Ktor",
  GRADLE_KOTLIN_DSL: "Gradle (Kotlin DSL)",
};

export function formatIdentifier(text?: string | null): string {
  if (!text) return "";
  const known = KNOWN[text.toUpperCase()];
  if (known) return known;
  return text
    .split("_")
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1).toLowerCase())
    .join(" ");
}
