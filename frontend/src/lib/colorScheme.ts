export const COLOR_SCHEME_KEY = "devforge:color-scheme";

export type Scheme = "light" | "dark";

function meta(): HTMLMetaElement | null {
  return document.querySelector('meta[name="color-scheme"]');
}

export function systemScheme(): Scheme {
  return window.matchMedia("(prefers-color-scheme: dark)").matches
    ? "dark"
    : "light";
}

export function storedScheme(): Scheme | null {
  try {
    const value = window.localStorage.getItem(COLOR_SCHEME_KEY);
    return value === "light" || value === "dark" ? value : null;
  } catch {
    return null;
  }
}

export function renderedScheme(): Scheme {
  return storedScheme() ?? systemScheme();
}

export function applyStoredScheme() {
  const el = meta();
  if (el) el.content = storedScheme() ?? "light dark";
}

export function toggleScheme(): Scheme {
  const target: Scheme = renderedScheme() === "dark" ? "light" : "dark";
  try {
    if (target === systemScheme()) {
      window.localStorage.removeItem(COLOR_SCHEME_KEY);
    } else {
      window.localStorage.setItem(COLOR_SCHEME_KEY, target);
    }
  } catch {}
  const el = meta();
  if (el)
    el.content =
      storedScheme() ?? (target === systemScheme() ? "light dark" : target);
  return target;
}
