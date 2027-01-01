import type { RepositoryOptions, RepositoryOptionsRequest } from "@/types/api";

export const LICENSES = [
  { value: "mit", label: "MIT" },
  { value: "apache-2.0", label: "Apache 2.0" },
  { value: "bsd-3-clause", label: "BSD 3-Clause" },
  { value: "bsd-2-clause", label: "BSD 2-Clause" },
  { value: "mpl-2.0", label: "Mozilla Public License 2.0" },
  { value: "gpl-3.0", label: "GNU GPL v3" },
  { value: "agpl-3.0", label: "GNU AGPL v3" },
  { value: "lgpl-3.0", label: "GNU LGPL v3" },
  { value: "unlicense", label: "The Unlicense" },
] as const;

export const MAX_TOPICS = 20;

const TOPIC = /^[a-z0-9][a-z0-9-]{0,49}$/;
const BRANCH =
  /^(?!-)(?!\/)(?!.*\/\/)(?!.*\.\.)(?!.*\/$)(?!.*\.lock$)[A-Za-z0-9._/-]+$/;

export const defaultRepositoryOptions = (): RepositoryOptions => ({
  visibility: "private",
  defaultBranch: "",
  protectDefaultBranch: false,
  topics: [],
  license: "",
  codeOwners: false,
});

/** Lowercases and turns spaces into hyphens, the way GitHub suggests topics. */
export function normalizeTopic(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/\s+/g, "-")
    .replace(/[^a-z0-9-]/g, "")
    .replace(/^-+/, "")
    .slice(0, 50);
}

export function addTopics(topics: string[], raw: string): string[] {
  const next = [...topics];
  for (const part of raw.split(",")) {
    const topic = normalizeTopic(part);
    if (
      topic &&
      TOPIC.test(topic) &&
      !next.includes(topic) &&
      next.length < MAX_TOPICS
    ) {
      next.push(topic);
    }
  }
  return next;
}

export function repositoryOptionErrors(o: RepositoryOptions): string[] {
  const errors: string[] = [];
  const branch = o.defaultBranch.trim();
  if (branch && (branch.length > 100 || !BRANCH.test(branch))) {
    errors.push("Default branch is not a valid branch name");
  }
  if (o.topics.length > MAX_TOPICS)
    errors.push(`Use at most ${MAX_TOPICS} topics`);
  return errors;
}

/** The request body: blank fields are left out so the server keeps its defaults. */
export function toRequest(o: RepositoryOptions): RepositoryOptionsRequest {
  return {
    visibility: o.visibility,
    defaultBranch: o.defaultBranch.trim() || undefined,
    protectDefaultBranch: o.protectDefaultBranch,
    topics: o.topics,
    license: o.license || undefined,
    codeOwners: o.codeOwners,
  };
}

export function hasChoices(o: RepositoryOptions): boolean {
  return (
    o.visibility !== "private" ||
    o.defaultBranch.trim() !== "" ||
    o.protectDefaultBranch ||
    o.topics.length > 0 ||
    o.license !== "" ||
    o.codeOwners
  );
}
