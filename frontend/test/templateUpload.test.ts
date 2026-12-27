import { describe, expect, it } from "vitest";
import { ApiClientError } from "../src/lib/api/client";
import { checkFile, describeFailure } from "../src/lib/templateUpload";

const apiError = (
  status: number,
  message: string,
  validationErrors?: Record<string, string>,
) => new ApiClientError({ status, error: "x", message, validationErrors });

describe("checkFile", () => {
  it("accepts small zip files only", () => {
    expect(checkFile(new File(["x"], "t.zip"))).toBeNull();
    expect(checkFile(new File(["x"], "t.tar.gz"))).toMatch(/zip/);
    expect(checkFile(new File([], "t.zip"))).toMatch(/empty/);
  });
});

describe("describeFailure", () => {
  it("puts validator problems on the render stage", () => {
    const failure = describeFailure(
      apiError(422, "1 problem(s) found", { "base/a.tmpl": "uses .Vars.X" }),
    );
    expect(failure.stage).toBe("render");
    expect(failure.problems).toEqual([
      { path: "base/a.tmpl", message: "uses .Vars.X" },
    ]);
  });

  it("recognizes manifest, conflict and archive errors", () => {
    expect(
      describeFailure(apiError(422, "template.yaml: name is required")).stage,
    ).toBe("manifest");
    expect(describeFailure(apiError(409, "bump version")).stage).toBe("store");
    expect(describeFailure(apiError(422, "unsafe path in archive")).stage).toBe(
      "unpack",
    );
    expect(describeFailure(apiError(503, "down")).message).toMatch(
      /not reachable/,
    );
  });
});
