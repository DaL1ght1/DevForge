import { api } from "./client";
import type {
  NotificationFeed,
  NotificationType,
  SlackSettings,
} from "@/types/api";

export const notificationsApi = {
  feed(): Promise<NotificationFeed> {
    return api.get<NotificationFeed>("/notifications");
  },

  markRead(id: string): Promise<void> {
    return api.post<void>(`/notifications/${encodeURIComponent(id)}/read`);
  },

  markAllRead(): Promise<void> {
    return api.post<void>("/notifications/read-all");
  },

  slack(workspaceId: string): Promise<SlackSettings> {
    return api.get<SlackSettings>(
      `/workspaces/${encodeURIComponent(workspaceId)}/notifications`,
    );
  },

  updateSlack(
    workspaceId: string,
    body: { slackWebhook?: string | null; events: NotificationType[] },
  ): Promise<SlackSettings> {
    return api.put<SlackSettings>(
      `/workspaces/${encodeURIComponent(workspaceId)}/notifications`,
      body,
    );
  },

  testSlack(workspaceId: string): Promise<{ delivered: boolean }> {
    return api.post<{ delivered: boolean }>(
      `/workspaces/${encodeURIComponent(workspaceId)}/notifications/test`,
    );
  },
};
