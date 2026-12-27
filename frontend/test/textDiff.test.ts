import { describe, expect, it } from "vitest";
import { diffLines, hunks, MAX_DIFF_LINES } from "../src/lib/textDiff";

const kinds = (before: string, after: string) =>
  diffLines(before, after)!.map((l) => `${l.kind[0]}:${l.text}`);

describe("diffLines", () => {
  it("marks added, removed and unchanged lines", () => {
    expect(kinds("a\nb\nc\n", "a\nx\nc\nd\n")).toEqual([
      "s:a",
      "d:b",
      "a:x",
      "s:c",
      "a:d",
    ]);
  });

  it("numbers lines on both sides", () => {
    const lines = diffLines("one\ntwo", "zero\none\ntwo")!;
    expect(lines[0]).toEqual({ kind: "add", text: "zero", newNo: 1 });
    expect(lines[2]).toEqual({ kind: "same", text: "two", oldNo: 2, newNo: 3 });
  });

  it("handles empty sides and windows line endings", () => {
    expect(kinds("", "a")).toEqual(["a:a"]);
    expect(kinds("a\r\nb", "a\nb")).toEqual(["s:a", "s:b"]);
  });

  it("refuses files too large to diff in the browser", () => {
    expect(diffLines("x\n".repeat(MAX_DIFF_LINES + 1), "y")).toBeNull();
  });
});

describe("hunks", () => {
  it("collapses long unchanged runs around changes", () => {
    const before = Array.from({ length: 20 }, (_, i) => `l${i}`).join("\n");
    const after = before.replace("l10", "changed");
    const result = hunks(diffLines(before, after)!, 2);
    expect(result).toHaveLength(1);
    expect(result[0].skippedBefore).toBe(8);
    expect(result[0].lines.map((l) => l.kind)).toEqual([
      "same",
      "same",
      "del",
      "add",
      "same",
      "same",
    ]);
  });
});
