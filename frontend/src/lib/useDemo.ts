"use client";

import { useEffect, useState } from "react";
import { demoApi, type DemoInfo } from "@/lib/api/demo";

export const DEMO_OFF: DemoInfo = {
  enabled: false,
  githubOrg: null,
  dailyLimit: null,
  retentionHours: null,
};

let cached: Promise<DemoInfo> | null = null;

function loadDemo(): Promise<DemoInfo> {
  cached ??= demoApi.info().catch(() => {
    cached = null;
    return DEMO_OFF;
  });
  return cached;
}

/** Whether this deployment is the hosted demo. Null until known; fetched once per page load. */
export function useDemo(): DemoInfo | null {
  const [info, setInfo] = useState<DemoInfo | null>(null);
  useEffect(() => {
    let cancelled = false;
    loadDemo().then((value) => {
      if (!cancelled) setInfo(value);
    });
    return () => {
      cancelled = true;
    };
  }, []);
  return info;
}
