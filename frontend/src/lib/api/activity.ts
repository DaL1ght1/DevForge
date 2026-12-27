import { API_BASE_URL, api } from "./client";
import type { AuditFeed, AuditFilter } from "@/types/api";

function filterParams(filter: AuditFilter): URLSearchParams {
  const params = new URLSearchParams();
  if (filter.resourceType) params.set("resourceType", filter.resourceType);
  if (filter.actor?.trim()) params.set("actor", filter.actor.trim());
  if (filter.from) params.set("from", filter.from);
  if (filter.to) params.set("to", filter.to);
  return params;
}

export const activityApi = {
  workspace(
    workspaceId: string,
    filter: AuditFilter = {},
    cursor?: string | null,
    size = 30,
  ): Promise<AuditFeed> {
    const params = filterParams(filter);
    params.set("size", String(size));
    if (cursor) params.set("cursor", cursor);
    return api.get<AuditFeed>(
      `/workspaces/${encodeURIComponent(workspaceId)}/activity?${params}`,
    );
  },

  service(
    serviceId: string,
    cursor?: string | null,
    size = 30,
  ): Promise<AuditFeed> {
    const params = new URLSearchParams({ size: String(size) });
    if (cursor) params.set("cursor", cursor);
    return api.get<AuditFeed>(
      `/services/${encodeURIComponent(serviceId)}/activity?${params}`,
    );
  },

  exportUrl(workspaceId: string, filter: AuditFilter = {}): string {
    const params = filterParams(filter).toString();
    return `${API_BASE_URL}/workspaces/${encodeURIComponent(workspaceId)}/activity/export${params ? `?${params}` : ""}`;
  },
};
