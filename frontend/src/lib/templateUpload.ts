import { ApiClientError } from "./api/client";

export const UPLOAD_STAGES = [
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

export type UploadStage = (typeof UPLOAD_STAGES)[number]["id"];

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
  const message = error.message;
  if (error.status === 409) return { stage: "store", message, problems };
  if (problems.length > 0) return { stage: "render", message, problems };
  if (message.startsWith("template.yaml")) {
    return { stage: "manifest", message, problems };
  }
  if (error.status === 503) {
    return {
      stage: "render",
      message:
        "The template checker is not reachable right now. Try again in a minute.",
      problems,
    };
  }
  return { stage: "unpack", message, problems };
}
