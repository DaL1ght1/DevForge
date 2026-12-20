"use client";

import { useEffect, useState } from "react";
import { Moon, Sun } from "lucide-react";
import {
  Scheme,
  applyStoredScheme,
  renderedScheme,
  toggleScheme,
} from "@/lib/colorScheme";
import { cn } from "@/lib/utils";

export function useColorScheme() {
  const [scheme, setScheme] = useState<Scheme | null>(null);

  useEffect(() => {
    applyStoredScheme();
    const sync = () => setScheme(renderedScheme());
    queueMicrotask(sync);
    const media = window.matchMedia("(prefers-color-scheme: dark)");
    media.addEventListener("change", sync);
    return () => media.removeEventListener("change", sync);
  }, []);

  return {
    scheme,
    toggle: () => setScheme(toggleScheme()),
  };
}

export function ThemeToggle({ className }: { className?: string }) {
  const { scheme, toggle } = useColorScheme();
  const next = scheme === "dark" ? "light" : "dark";

  return (
    <button
      type="button"
      onClick={toggle}
      aria-label={`Switch to ${next} theme`}
      title={`Switch to ${next} theme`}
      className={cn(
        "inline-flex size-8 items-center justify-center rounded-[5px] text-ink-3 hover:bg-raised hover:text-ink",
        className,
      )}
    >
      {scheme === "dark" ? (
        <Sun className="size-4" />
      ) : (
        <Moon className="size-4" />
      )}
    </button>
  );
}
