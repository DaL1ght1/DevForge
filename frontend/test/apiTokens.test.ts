import { describe, expect, it } from "vitest";
import { tokenFormErrors, tokenState, toggleScope } from "../src/lib/apiTokens";
import type { ApiTokenResponse } from "../src/types/api";

const base: ApiTokenResponse = {
  id: "1",
  name: "ci",
  prefix: "dfp_abcdefgh",
  workspaceId: "w",
  workspaceName: "Acme",
  scopes: ["services:read"],
  createdAt: "2027-01-01T00:00:00Z",
  expiresAt: null,
  lastUsedAt: null,
  revokedAt: null,
};

describe("api tokens", () => {
  it("derives the state", () => {
    const now = Date.parse("2027-02-01T00:00:00Z");
    expect(tokenState(base, now)).toBe("active");
    expect(
      tokenState({ ...base, expiresAt: "2027-01-15T00:00:00Z" }, now),
    ).toBe("expired");
    expect(
      tokenState({ ...base, revokedAt: "2027-01-02T00:00:00Z" }, now),
    ).toBe("revoked");
  });

  it("keeps write and read scopes consistent", () => {
    expect(toggleScope([], "services:write", true)).toEqual([
      "services:read",
      "services:write",
    ]);
    expect(
      toggleScope(["services:read", "services:write"], "services:read", false),
    ).toEqual([]);
    expect(toggleScope(["templates:read"], "services:read", true)).toEqual([
      "services:read",
      "templates:read",
    ]);
  });

  it("validates the form", () => {
    expect(tokenFormErrors({ name: " ", workspaceId: "", scopes: [] })).toEqual(
      {
        name: expect.any(String),
        workspaceId: expect.any(String),
        scopes: expect.any(String),
      },
    );
    expect(
      tokenFormErrors({
        name: "ci",
        workspaceId: "w",
        scopes: ["services:read"],
      }),
    ).toEqual({});
  });
});
