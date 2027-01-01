import { describe, expect, it } from "vitest";
import {
  allRead,
  badgeLabel,
  relativeTime,
  withRead,
} from "../src/lib/notifications";
import type { NotificationFeed } from "../src/types/api";

const feed: NotificationFeed = {
  unread: 2,
  items: [
    {
      id: "a",
      type: "SERVICE_READY",
      title: "a",
      body: null,
      link: null,
      read: false,
      createdAt: "2027-01-01T10:00:00Z",
    },
    {
      id: "b",
      type: "TEMPLATE_UPDATE",
      title: "b",
      body: null,
      link: null,
      read: false,
      createdAt: "2027-01-01T09:00:00Z",
    },
  ],
};

describe("notifications", () => {
  it("formats relative times", () => {
    const now = Date.parse("2027-01-01T12:00:00Z");
    expect(relativeTime("2027-01-01T11:59:30Z", now)).toBe("just now");
    expect(relativeTime("2027-01-01T11:15:00Z", now)).toBe("45 min ago");
    expect(relativeTime("2027-01-01T09:00:00Z", now)).toBe("3 h ago");
    expect(relativeTime("2026-12-31T10:00:00Z", now)).toBe("yesterday");
  });

  it("caps the badge", () => {
    expect(badgeLabel(0)).toBeNull();
    expect(badgeLabel(3)).toBe("3");
    expect(badgeLabel(12)).toBe("9+");
  });

  it("marks items read locally", () => {
    const once = withRead(feed, "a");
    expect(once.unread).toBe(1);
    expect(withRead(once, "a")).toBe(once);
    expect(allRead(feed).unread).toBe(0);
  });
});
