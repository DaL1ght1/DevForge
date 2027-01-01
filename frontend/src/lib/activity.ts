import type { AuditAction, AuditEvent } from "@/types/api";

export type Tone = "neutral" | "ok" | "bad" | "warn";

export interface Described {
  actor: string;
  verb: string;
  target: string | null;
  note: string | null;
  tone: Tone;
}

const VERBS: Record<AuditAction, [string, Tone]> = {
  WORKSPACE_CREATED: ["created the workspace", "neutral"],
  MEMBER_ADDED: ["added", "neutral"],
  MEMBER_REMOVED: ["removed", "warn"],
  GITHUB_CONNECTED: ["connected GitHub account", "ok"],
  GITHUB_DISCONNECTED: ["disconnected GitHub account", "warn"],
  SERVICE_CREATED: ["created service", "neutral"],
  SERVICE_RETRIED: ["retried service", "neutral"],
  SERVICE_UPDATE_PROPOSED: ["proposed a template update for", "neutral"],
  SERVICE_DELETED: ["deleted service", "warn"],
  SERVICE_PUSHED: ["pushed", "ok"],
  SERVICE_FAILED: ["could not provision", "bad"],
  APPLICATION_CREATED: ["created application", "neutral"],
  APPLICATION_PUSHED: ["pushed", "ok"],
  APPLICATION_FAILED: ["could not provision", "bad"],
  TEMPLATE_UPLOADED: ["uploaded a draft of", "neutral"],
  TEMPLATE_IMPORTED: ["imported a draft of", "neutral"],
  TEMPLATE_PUBLISHED: ["published", "ok"],
  TEMPLATE_DEPRECATED: ["deprecated a version of", "warn"],
  TEMPLATE_SHARING_REQUESTED: ["asked to share", "neutral"],
  TEMPLATE_MADE_PRIVATE: ["made private", "neutral"],
  TEMPLATE_APPROVED: ["approved sharing", "ok"],
  TEMPLATE_REJECTED: ["kept private", "warn"],
  TOKEN_CREATED: ["created the access token", "neutral"],
  TOKEN_REVOKED: ["revoked the access token", "warn"],
};

function text(value: unknown): string | null {
  if (typeof value === "string" && value.trim()) return value;
  if (typeof value === "number" || typeof value === "boolean")
    return String(value);
  if (Array.isArray(value) && value.length > 0) return value.join(", ");
  return null;
}

function note(event: AuditEvent): string | null {
  const d = event.details ?? {};
  switch (event.action) {
    case "SERVICE_CREATED":
      return d.template
        ? `from ${text(d.template)} ${text(d.version) ?? ""}`.trim()
        : null;
    case "SERVICE_DELETED":
      return d.repository === "none"
        ? "no repository to remove"
        : d.repository
          ? `repository ${text(d.repository)}`
          : null;
    case "SERVICE_PUSHED":
    case "APPLICATION_PUSHED":
      return "to GitHub";
    case "SERVICE_FAILED":
    case "APPLICATION_FAILED":
      return text(d.error);
    case "APPLICATION_CREATED":
      return d.services ? `with ${text(d.services)}` : null;
    case "MEMBER_ADDED":
      return d.role ? `as ${String(d.role).toLowerCase()}` : null;
    case "MEMBER_REMOVED":
      return d.left === true ? "left the workspace" : null;
    case "TEMPLATE_IMPORTED":
      return [
        text(d.version),
        d.repository ? `from ${text(d.repository)}` : null,
        d.path ? `/${text(d.path)}` : null,
        d.ref ? `@${text(d.ref)}` : null,
      ]
        .filter(Boolean)
        .join(" ")
        .replace(" /", "/");
    case "TEMPLATE_UPLOADED":
    case "TEMPLATE_PUBLISHED":
    case "TEMPLATE_DEPRECATED":
      return d.version ? `version ${text(d.version)}` : null;
    default:
      return null;
  }
}

export function describe(event: AuditEvent): Described {
  const [verb, tone] = VERBS[event.action] ?? [
    event.action.toLowerCase().replaceAll("_", " "),
    "neutral" as Tone,
  ];
  const selfLeft =
    event.action === "MEMBER_REMOVED" && event.details?.left === true;
  return {
    actor: event.actorName ?? "DevForge",
    verb: selfLeft ? "left" : verb,
    target:
      event.action === "WORKSPACE_CREATED" || selfLeft
        ? null
        : event.resourceName,
    note: selfLeft ? null : note(event),
    tone,
  };
}

export function dayLabel(iso: string, now = new Date()): string {
  const date = new Date(iso);
  const day = (d: Date) =>
    new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const diff = Math.round((day(now) - day(date)) / 86_400_000);
  if (diff === 0) return "Today";
  if (diff === 1) return "Yesterday";
  return new Intl.DateTimeFormat(undefined, {
    weekday: "long",
    month: "long",
    day: "numeric",
    ...(date.getFullYear() !== now.getFullYear() ? { year: "numeric" } : {}),
  }).format(date);
}

export function groupByDay(
  events: AuditEvent[],
  now = new Date(),
): { day: string; events: AuditEvent[] }[] {
  const groups: { day: string; events: AuditEvent[] }[] = [];
  for (const event of events) {
    const day = dayLabel(event.createdAt, now);
    const last = groups[groups.length - 1];
    if (last && last.day === day) last.events.push(event);
    else groups.push({ day, events: [event] });
  }
  return groups;
}
