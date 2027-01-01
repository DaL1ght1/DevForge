import type { ApiTokenResponse, TokenScope } from "@/types/api";

export const SCOPES: { scope: TokenScope; label: string; hint: string }[] = [
  {
    scope: "services:read",
    label: "Read services",
    hint: "List services and applications, follow their status",
  },
  {
    scope: "services:write",
    label: "Create services",
    hint: "Create, preview and retry services and applications",
  },
  {
    scope: "templates:read",
    label: "Read templates",
    hint: "Browse templates and their options",
  },
  {
    scope: "templates:write",
    label: "Publish templates",
    hint: "Upload, import and publish template versions",
  },
];

export const EXPIRY_OPTIONS: { days: number | null; label: string }[] = [
  { days: 30, label: "30 days" },
  { days: 90, label: "90 days" },
  { days: 365, label: "1 year" },
  { days: null, label: "Never" },
];

export type TokenState = "active" | "expired" | "revoked";

export function tokenState(
  token: ApiTokenResponse,
  now = Date.now(),
): TokenState {
  if (token.revokedAt) return "revoked";
  if (token.expiresAt && Date.parse(token.expiresAt) <= now) return "expired";
  return "active";
}

export function tokenFormErrors(input: {
  name: string;
  workspaceId: string;
  scopes: TokenScope[];
}): { name?: string; workspaceId?: string; scopes?: string } {
  const errors: { name?: string; workspaceId?: string; scopes?: string } = {};
  const name = input.name.trim();
  if (!name)
    errors.name = "Give the token a name, such as the CI job that uses it.";
  else if (name.length > 80) errors.name = "Use at most 80 characters.";
  if (!input.workspaceId) errors.workspaceId = "Choose a workspace.";
  if (input.scopes.length === 0)
    errors.scopes = "Choose at least one permission.";
  return errors;
}

/** Writing implies reading: picking a write scope adds its read scope. */
export function toggleScope(
  scopes: TokenScope[],
  scope: TokenScope,
  on: boolean,
): TokenScope[] {
  const next = new Set(scopes);
  if (on) {
    next.add(scope);
    if (scope.endsWith(":write"))
      next.add(scope.replace(":write", ":read") as TokenScope);
  } else {
    next.delete(scope);
    if (scope.endsWith(":read"))
      next.delete(scope.replace(":read", ":write") as TokenScope);
  }
  return SCOPES.map((s) => s.scope).filter((s) => next.has(s));
}
