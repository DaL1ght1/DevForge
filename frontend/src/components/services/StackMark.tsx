const STACKS: Record<string, { mark: string; hue: string }> = {
  spring: { mark: "Sb", hue: "#5fb832" },
  fastapi: { mark: "Fa", hue: "#05998b" },
  django: { mark: "Dj", hue: "#2b7a57" },
  express: { mark: "Ex", hue: "#7a8794" },
  nestjs: { mark: "Ne", hue: "#e0234e" },
  nextjs: { mark: "Nx", hue: "#6b7280" },
  gin: { mark: "Gi", hue: "#00add8" },
  axum: { mark: "Ax", hue: "#d9622b" },
  dotnet: { mark: ".N", hue: "#7a4fd6" },
  laravel: { mark: "Lv", hue: "#f05340" },
  ktor: { mark: "Kt", hue: "#a35cf0" },
};

function fallbackMark(name: string): string {
  const letters = name.replace(/[^A-Za-z]/g, "");
  return (
    letters.slice(0, 1).toUpperCase() + letters.slice(1, 2).toLowerCase() || "?"
  );
}

export function StackMark({
  logo,
  name,
  size = "md",
}: {
  logo?: string | null;
  name: string;
  size?: "sm" | "md";
}) {
  const stack = logo ? STACKS[logo] : undefined;
  const hue = stack?.hue ?? "var(--ink-3)";
  return (
    <span
      aria-hidden
      className={`inline-grid shrink-0 place-items-center rounded-md border font-mono font-semibold ${
        size === "sm" ? "size-6 text-[10px]" : "size-10 text-sm"
      }`}
      style={{
        color: hue,
        borderColor: `color-mix(in oklab, ${hue} 45%, transparent)`,
        background: `color-mix(in oklab, ${hue} 12%, transparent)`,
      }}
    >
      {stack?.mark ?? fallbackMark(name)}
    </span>
  );
}
