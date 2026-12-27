import { describe as suite, expect, it } from "vitest";
import { describe, groupByDay } from "../src/lib/activity";
import type { AuditEvent } from "../src/types/api";

const event = (overrides: Partial<AuditEvent>): AuditEvent => ({
  id: "1",
  action: "SERVICE_CREATED",
  resourceType: "SERVICE",
  resourceId: "s1",
  resourceName: "billing",
  actorName: "alex",
  details: {},
  createdAt: "2026-12-27T10:00:00Z",
  ...overrides,
});

suite("describe", () => {
  it("builds a sentence from the event", () => {
    expect(
      describe(
        event({ details: { template: "Spring Boot", version: "2.0.0" } }),
      ),
    ).toEqual({
      actor: "alex",
      verb: "created service",
      target: "billing",
      note: "from Spring Boot 2.0.0",
      tone: "neutral",
    });
  });

  it("credits DevForge for provisioning outcomes", () => {
    const failed = describe(
      event({
        action: "SERVICE_FAILED",
        actorName: null,
        details: { error: "rate limited" },
      }),
    );
    expect(failed.actor).toBe("DevForge");
    expect(failed.note).toBe("rate limited");
    expect(failed.tone).toBe("bad");
  });

  it("reads a member leaving as one action", () => {
    const left = describe(
      event({
        action: "MEMBER_REMOVED",
        resourceType: "MEMBER",
        details: { left: true },
      }),
    );
    expect(left.verb).toBe("left");
    expect(left.target).toBeNull();
  });

  it("describes GitHub imports with their source", () => {
    expect(
      describe(
        event({
          action: "TEMPLATE_IMPORTED",
          details: {
            version: "1.0.0",
            repository: "acme/templates",
            path: "svc",
            ref: "main",
          },
        }),
      ).note,
    ).toBe("1.0.0 from acme/templates/svc @main");
  });
});

suite("groupByDay", () => {
  it("groups consecutive events under day labels", () => {
    const now = new Date("2026-12-27T18:00:00");
    const groups = groupByDay(
      [
        event({ id: "a", createdAt: "2026-12-27T12:00:00" }),
        event({ id: "b", createdAt: "2026-12-27T09:00:00" }),
        event({ id: "c", createdAt: "2026-12-26T09:00:00" }),
      ],
      now,
    );
    expect(groups.map((g) => [g.day, g.events.length])).toEqual([
      ["Today", 2],
      ["Yesterday", 1],
    ]);
  });
});
