"use client";

import { useEffect, useId, useRef, useSyncExternalStore } from "react";
import { useRouter } from "next/navigation";
import { ArrowUpCircle, Bell, CheckCircle2, XCircle } from "lucide-react";
import { notificationsApi } from "@/lib/api/notifications";
import {
  allRead,
  badgeLabel,
  POLL_MS,
  relativeTime,
  withRead,
} from "@/lib/notifications";
import { cn } from "@/lib/utils";
import type { NotificationFeed, NotificationType } from "@/types/api";

const EMPTY: NotificationFeed = { items: [], unread: 0 };

let feed: NotificationFeed = EMPTY;
const listeners = new Set<() => void>();
let timer: ReturnType<typeof setInterval> | null = null;
let inFlight = false;

function publish(next: NotificationFeed) {
  feed = next;
  listeners.forEach((l) => l());
}

function refresh() {
  if (inFlight || document.visibilityState === "hidden") return;
  inFlight = true;
  notificationsApi
    .feed()
    .then(publish)
    .catch(() => {})
    .finally(() => {
      inFlight = false;
    });
}

function onVisible() {
  if (document.visibilityState === "visible") refresh();
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  if (listeners.size === 1) {
    refresh();
    timer = setInterval(refresh, POLL_MS);
    document.addEventListener("visibilitychange", onVisible);
  }
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      if (timer) clearInterval(timer);
      timer = null;
      document.removeEventListener("visibilitychange", onVisible);
    }
  };
}

const ICONS: Record<
  NotificationType,
  { icon: typeof Bell; className: string }
> = {
  SERVICE_READY: { icon: CheckCircle2, className: "text-ok" },
  PROVISIONING_FAILED: { icon: XCircle, className: "text-bad" },
  TEMPLATE_UPDATE: { icon: ArrowUpCircle, className: "text-signal-text" },
};

export function NotificationBell({
  placement,
}: {
  placement: "sidebar" | "header";
}) {
  const current = useSyncExternalStore(
    subscribe,
    () => feed,
    () => EMPTY,
  );
  const router = useRouter();
  const panelId = useId();
  const panel = useRef<HTMLDivElement>(null);
  const badge = badgeLabel(current.unread);

  useEffect(() => {
    const el = panel.current;
    if (!el) return;
    const onToggle = (e: Event) => {
      if ((e as ToggleEvent).newState === "open") refresh();
    };
    el.addEventListener("toggle", onToggle);
    return () => el.removeEventListener("toggle", onToggle);
  }, []);

  const open = (id: string, link: string | null, read: boolean) => {
    if (!read) {
      publish(withRead(feed, id));
      notificationsApi.markRead(id).catch(() => {});
    }
    panel.current?.hidePopover();
    if (link) router.push(link);
  };

  const markAll = () => {
    publish(allRead(feed));
    notificationsApi.markAllRead().catch(refresh);
  };

  return (
    <>
      <button
        type="button"
        popoverTarget={panelId}
        aria-label={
          current.unread > 0
            ? `Notifications, ${current.unread} unread`
            : "Notifications"
        }
        title="Notifications"
        className={cn(
          "relative inline-flex items-center justify-center rounded-[5px] text-ink-3 hover:bg-raised hover:text-ink",
          placement === "header" ? "size-9 text-ink-2" : "size-8",
        )}
      >
        <Bell className={placement === "header" ? "size-5" : "size-4"} />
        {badge && (
          <span className="tabular absolute -right-0.5 -top-0.5 grid h-4 min-w-4 place-items-center rounded-full bg-signal px-1 text-[10px] font-bold leading-none text-white">
            {badge}
          </span>
        )}
      </button>
      <div
        ref={panel}
        id={panelId}
        popover="auto"
        aria-label="Notifications"
        className={cn(
          "notification-panel m-0 w-[min(24rem,calc(100vw-1rem))] overflow-hidden rounded-lg border border-line bg-panel p-0 text-ink shadow-xl",
          placement === "sidebar"
            ? "bottom-16 left-3 top-auto"
            : "left-auto right-2 top-14",
        )}
      >
        <div className="flex items-center justify-between border-b border-line px-4 py-2.5">
          <p className="font-condensed text-lg font-bold">Notifications</p>
          {current.unread > 0 && (
            <button
              type="button"
              onClick={markAll}
              className="text-xs font-medium text-cyan hover:underline"
            >
              Mark all read
            </button>
          )}
        </div>
        {current.items.length === 0 ? (
          <p className="px-4 py-8 text-center text-sm text-ink-2">
            Nothing yet. You will hear here when a service is ready, fails, or
            its template gets a new version.
          </p>
        ) : (
          <ul className="max-h-[min(28rem,70vh)] overflow-auto py-1">
            {current.items.map((n) => {
              const { icon: Icon, className } = ICONS[n.type];
              return (
                <li key={n.id}>
                  <button
                    type="button"
                    onClick={() => open(n.id, n.link, n.read)}
                    className={cn(
                      "flex w-full gap-3 px-4 py-2.5 text-left hover:bg-raised",
                      !n.read && "bg-cyan-wash/40",
                    )}
                  >
                    <Icon className={cn("mt-0.5 size-4 shrink-0", className)} />
                    <span className="min-w-0 flex-1">
                      <span
                        className={cn(
                          "block text-sm",
                          n.read ? "text-ink-2" : "font-medium text-ink",
                        )}
                      >
                        {n.title}
                      </span>
                      {n.body && (
                        <span className="line-clamp-2 break-words text-xs text-ink-3">
                          {n.body}
                        </span>
                      )}
                      <span className="text-[11px] text-ink-3">
                        {relativeTime(n.createdAt)}
                      </span>
                    </span>
                    {!n.read && (
                      <span
                        aria-label="Unread"
                        className="mt-1.5 size-2 shrink-0 rounded-full bg-signal"
                      />
                    )}
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </>
  );
}
