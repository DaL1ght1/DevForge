import type { NotificationFeed } from "@/types/api";

export const POLL_MS = 60_000;

export function relativeTime(iso: string, now = Date.now()): string {
  const seconds = Math.max(
    0,
    Math.round((now - new Date(iso).getTime()) / 1000),
  );
  if (seconds < 60) return "just now";
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  const days = Math.round(hours / 24);
  if (days < 7) return days === 1 ? "yesterday" : `${days} days ago`;
  return new Date(iso).toLocaleDateString();
}

export function badgeLabel(unread: number): string | null {
  if (unread <= 0) return null;
  return unread > 9 ? "9+" : String(unread);
}

/** Marks one item read locally so the bell updates before the server answers. */
export function withRead(feed: NotificationFeed, id: string): NotificationFeed {
  let changed = false;
  const items = feed.items.map((n) => {
    if (n.id !== id || n.read) return n;
    changed = true;
    return { ...n, read: true };
  });
  return changed ? { items, unread: Math.max(0, feed.unread - 1) } : feed;
}

export function allRead(feed: NotificationFeed): NotificationFeed {
  return { items: feed.items.map((n) => ({ ...n, read: true })), unread: 0 };
}
