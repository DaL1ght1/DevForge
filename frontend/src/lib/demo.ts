import type { DemoQuota } from "@/lib/api/demo";

/** The repository name the demo will use: the service name plus a short suffix from its ID. */
export function demoRepositoryName(serviceName: string): string {
  return `${serviceName || "service-name"}-xxxxxx`;
}

export function quotaLabel(quota: DemoQuota, now: Date = new Date()): string {
  if (quota.remaining > 0) {
    return `${quota.remaining} of ${quota.limit} left today`;
  }
  if (!quota.resetsAt) return "No repositories left today";
  const reset = new Date(quota.resetsAt);
  const minutes = Math.max(
    1,
    Math.ceil((reset.getTime() - now.getTime()) / 60000),
  );
  if (minutes < 60) return `Next repository in ${minutes} min`;
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return rest === 0
    ? `Next repository in ${hours} h`
    : `Next repository in ${hours} h ${rest} min`;
}
