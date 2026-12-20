export type StatusVariant = "success" | "warning" | "danger" | "default";

export type StatusTone = "live" | "working" | "failed" | "idle";

export interface StatusInfo {
  label: string;
  variant: StatusVariant;
  tone: StatusTone;
  stage: number;
}

export function statusInfo(status: string): StatusInfo {
  switch (status) {
    case "PENDING":
      return { label: "Queued", variant: "warning", tone: "working", stage: 1 };
    case "CREATING":
      return {
        label: "Generating",
        variant: "warning",
        tone: "working",
        stage: 2,
      };
    case "PUSHED":
      return { label: "On GitHub", variant: "success", tone: "live", stage: 4 };
    case "DEPLOYED":
      return { label: "Deployed", variant: "success", tone: "live", stage: 4 };
    case "FAILED":
      return { label: "Failed", variant: "danger", tone: "failed", stage: 0 };
    case "DELETING":
      return {
        label: "Removing",
        variant: "default",
        tone: "working",
        stage: 0,
      };
    default:
      return {
        label: status.toLowerCase(),
        variant: "default",
        tone: "idle",
        stage: 0,
      };
  }
}

export function statusBadge(status: string): {
  label: string;
  variant: StatusVariant;
} {
  const { label, variant } = statusInfo(status);
  return { label, variant };
}

export function isInProgress(status: string): boolean {
  return status === "CREATING" || status === "PENDING" || status === "DELETING";
}

export function templateKey(sourcePath?: string): string | null {
  if (!sourcePath) return null;
  const parts = sourcePath.replace(/\\/g, "/").split("/").filter(Boolean);
  return parts.at(-1) ?? null;
}
