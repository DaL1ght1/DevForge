import { describe, expect, it } from "vitest";
import {
  addTopics,
  defaultRepositoryOptions,
  hasChoices,
  MAX_TOPICS,
  normalizeTopic,
  repositoryOptionErrors,
  toRequest,
} from "../src/lib/repositoryOptions";

describe("topics", () => {
  it("normalizes like GitHub and skips duplicates", () => {
    expect(normalizeTopic("  Spring Boot! ")).toBe("spring-boot");
    expect(addTopics(["java"], "Java, payments ,, spring boot")).toEqual([
      "java",
      "payments",
      "spring-boot",
    ]);
  });

  it("stops at the GitHub limit", () => {
    const many = Array.from({ length: MAX_TOPICS }, (_, i) => `t${i}`);
    expect(addTopics(many, "extra")).toHaveLength(MAX_TOPICS);
  });
});

describe("repositoryOptionErrors", () => {
  it("accepts an empty branch and common branch names", () => {
    for (const branch of ["", "main", "trunk", "release/1.0"]) {
      expect(
        repositoryOptionErrors({
          ...defaultRepositoryOptions(),
          defaultBranch: branch,
        }),
      ).toEqual([]);
    }
  });

  it("rejects branch names git refuses", () => {
    for (const branch of ["-x", "a..b", "a//b", "a/", "x.lock", "has space"]) {
      expect(
        repositoryOptionErrors({
          ...defaultRepositoryOptions(),
          defaultBranch: branch,
        }),
      ).toEqual(["Default branch is not a valid branch name"]);
    }
  });
});

describe("hasChoices", () => {
  it("is false for the defaults", () => {
    expect(hasChoices(defaultRepositoryOptions())).toBe(false);
    expect(hasChoices({ ...defaultRepositoryOptions(), license: "mit" })).toBe(
      true,
    );
  });
});

describe("toRequest", () => {
  it("leaves blank fields out so the server keeps its defaults", () => {
    const body = toRequest({
      ...defaultRepositoryOptions(),
      defaultBranch: "  ",
    });
    expect(body.defaultBranch).toBeUndefined();
    expect(body.license).toBeUndefined();
    expect(body.visibility).toBe("private");
  });
});
