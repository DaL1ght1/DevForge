import { ApiClientError } from "./api/client";
import type { TemplateImportJobResponse } from "@/types/api";

const CHECKS = [
  { id: "unpack", label: "Unpack", detail: "Safe paths, 2,000 files, 20 MB" },
  {
    id: "manifest",
    label: "Read template.yaml",
    detail: "Fields, variables, features",
  },
  {
    id: "render",
    label: "Validate and render",
    detail: "Every profile, like CI",
  },
  { id: "store", label: "Save draft", detail: "Private until you publish" },
] as const;

export const UPLOAD_STAGES = CHECKS;

export const GITHUB_STAGES = [
  {
    id: "fetch",
    label: "Download",
    detail: "Through the workspace's GitHub app",
  },
  ...CHECKS,
] as const;

export type UploadStage = (typeof GITHUB_STAGES)[number]["id"];

export interface UploadProblem {
  path: string;
  message: string;
}

export interface UploadFailure {
  stage: UploadStage;
  message: string;
  problems: UploadProblem[];
}

export const MAX_UPLOAD_BYTES = 10 * 1024 * 1024;

export function checkFile(file: File): string | null {
  if (!/\.zip$/i.test(file.name)) return "Choose a .zip file";
  if (file.size === 0) return "This file is empty";
  if (file.size > MAX_UPLOAD_BYTES) return "Zip files can be at most 10 MB";
  return null;
}

const REPOSITORY = /^[A-Za-z0-9_.-]{1,100}\/[A-Za-z0-9_.-]{1,100}$/;

/** Accepts owner/name or a github.com URL, including /tree/<ref>/<folder> links. */
export function parseRepository(
  input: string,
): { repository: string; ref?: string; path?: string } | null {
  let value = input.trim().replace(/\.git$/, "");
  const url = value.match(
    /^(?:https?:\/\/)?(?:www\.)?github\.com\/([^/]+\/[^/]+)(?:\/tree\/([^/]+)(?:\/(.+))?)?\/?$/,
  );
  if (url) {
    value = url[1];
    if (!REPOSITORY.test(value)) return null;
    return {
      repository: value,
      ...(url[2] ? { ref: url[2] } : {}),
      ...(url[3] ? { path: url[3].replace(/\/$/, "") } : {}),
    };
  }
  return REPOSITORY.test(value) ? { repository: value } : null;
}

const FETCH_MESSAGES = [
  "repository or ref not found",
  "no template.yaml in that folder",
  "template folder is too large",
  "template folder contains",
  "folder must be",
  "Downloading from GitHub",
  "GitHub import",
];

function stageOf(
  message: string,
  status: number | null,
  problems: UploadProblem[],
): UploadStage {
  if (FETCH_MESSAGES.some((m) => message.startsWith(m))) return "fetch";
  if (status === 409 || /bump version|already named/.test(message))
    return "store";
  if (problems.length > 0) return "render";
  if (message.startsWith("template.yaml")) return "manifest";
  if (message.startsWith("Template validation")) return "render";
  if (status === 503) return "render";
  return "unpack";
}

/** Maps the API's answer to the check that stopped the upload. */
export function describeFailure(error: unknown): UploadFailure {
  if (!(error instanceof ApiClientError)) {
    return {
      stage: "unpack",
      message: error instanceof Error ? error.message : "The upload failed",
      problems: [],
    };
  }
  const problems = Object.entries(error.validationErrors ?? {}).map(
    ([path, message]) => ({ path, message }),
  );
  const message =
    error.status === 503
      ? "The template checker is not reachable right now. Try again in a minute."
      : error.message;
  return {
    stage: stageOf(error.message, error.status, problems),
    message,
    problems,
  };
}

export function describeJobFailure(
  job: TemplateImportJobResponse,
): UploadFailure {
  const problems = job.issues.map(({ path, message }) => ({
    path: path || ".",
    message,
  }));
  const message = job.message ?? "The import failed";
  return { stage: stageOf(message, null, problems), message, problems };
}
