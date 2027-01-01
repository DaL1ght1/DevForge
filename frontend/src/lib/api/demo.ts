import { api } from "./client";

export interface DemoInfo {
  enabled: boolean;
  githubOrg: string | null;
  dailyLimit: number | null;
  retentionHours: number | null;
}

export interface DemoQuota {
  used: number;
  limit: number;
  remaining: number;
  resetsAt: string | null;
}

/** Fired after something that uses demo allowance, so the banner refreshes its count. */
export const DEMO_QUOTA_CHANGED = "devforge:demo-quota-changed";

export const demoApi = {
  info(): Promise<DemoInfo> {
    return api.get<DemoInfo>("/demo", { skipAuth: true });
  },

  quota(): Promise<DemoQuota> {
    return api.get<DemoQuota>("/demo/quota");
  },
};
