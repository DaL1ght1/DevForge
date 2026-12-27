import { describe, expect, it } from "vitest";
import { ApiClientError } from "../src/lib/api/client";
import {
  checkFile,
  describeFailure,
  describeJobFailure,
  parseRepository,
} from "../src/lib/templateUpload";
import type {
  TemplateImportJobResponse,
  TemplateIssue,
} from "../src/types/api";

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

describe("parseRepository", () => {
  it("reads owner/name and github links to folders", () => {
    expect(parseRepository("acme/templates")).toEqual({
      repository: "acme/templates",
    });
    expect(
      parseRepository(
        "https://github.com/acme/templates/tree/main/services/api/",
      ),
    ).toEqual({
      repository: "acme/templates",
      ref: "main",
      path: "services/api",
    });
    expect(parseRepository("github.com/acme/templates.git")).toEqual({
      repository: "acme/templates",
    });
    expect(parseRepository("acme")).toBeNull();
    expect(parseRepository("https://gitlab.com/acme/t")).toBeNull();
  });
});

describe("describeJobFailure", () => {
  const job = (message: string, issues: TemplateIssue[] = []) =>
    ({ message, issues }) as unknown as TemplateImportJobResponse;

  it("puts GitHub problems on the download stage", () => {
    expect(
      describeJobFailure(job("no template.yaml in that folder")).stage,
    ).toBe("fetch");
    expect(
      describeJobFailure(
        job("1 problem(s)", [{ severity: "error", path: "a", message: "b" }]),
      ).stage,
    ).toBe("render");
    expect(
      describeJobFailure(job("Version 1.0.0 of x already exists; bump version"))
        .stage,
    ).toBe("store");
  });
});
