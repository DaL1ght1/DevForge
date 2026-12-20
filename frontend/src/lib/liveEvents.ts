"use client";

import { useEffect, useRef, useState } from "react";
import { API_BASE_URL } from "@/lib/api/client";

export type ProgressStage = "RENDERING" | "CREATING_REPOSITORY" | "PUSHING";

export interface LiveEvent {
  jobId?: string | null;
  serviceId?: string | null;
  applicationId?: string | null;
  stage?: ProgressStage | "UPDATED" | null;
  at?: string;
}

export function useLiveEvents(
  path: string | null,
  onEvent: (event: LiveEvent) => void,
): { connected: boolean } {
  const [connected, setConnected] = useState(false);
  const handler = useRef(onEvent);

  useEffect(() => {
    handler.current = onEvent;
  }, [onEvent]);

  useEffect(() => {
    if (!path || typeof EventSource === "undefined") return;
    const source = new EventSource(`${API_BASE_URL}${path}`, {
      withCredentials: true,
    });
    source.onopen = () => setConnected(true);
    source.onerror = () => {
      setConnected(false);
    };
    source.addEventListener("progress", (message) => {
      try {
        handler.current(JSON.parse((message as MessageEvent<string>).data));
      } catch {}
    });
    return () => {
      source.close();
      setConnected(false);
    };
  }, [path]);

  return { connected };
}
