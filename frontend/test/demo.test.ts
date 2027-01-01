import { describe, expect, it } from "vitest";
import { demoRepositoryName, quotaLabel } from "../src/lib/demo";

const NOW = new Date("2027-01-02T12:00:00Z");

describe("quotaLabel", () => {
  it("counts what is left", () => {
    expect(
      quotaLabel({ used: 1, limit: 3, remaining: 2, resetsAt: null }, NOW),
    ).toBe("2 of 3 left today");
  });

  it("says when the next repository can be created", () => {
    const resetsAt = "2027-01-02T14:05:00Z";
    expect(quotaLabel({ used: 3, limit: 3, remaining: 0, resetsAt }, NOW)).toBe(
      "Next repository in 2 h 5 min",
    );
    expect(
      quotaLabel(
        { used: 3, limit: 3, remaining: 0, resetsAt: "2027-01-02T12:20:30Z" },
        NOW,
      ),
    ).toBe("Next repository in 21 min");
    expect(
      quotaLabel(
        { used: 3, limit: 3, remaining: 0, resetsAt: "2027-01-02T15:00:00Z" },
        NOW,
      ),
    ).toBe("Next repository in 3 h");
  });
});

describe("demoRepositoryName", () => {
  it("shows the suffix the demo adds", () => {
    expect(demoRepositoryName("orders")).toBe("orders-xxxxxx");
    expect(demoRepositoryName("")).toBe("service-name-xxxxxx");
  });
});
