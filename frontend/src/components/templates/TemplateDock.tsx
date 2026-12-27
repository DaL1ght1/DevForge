"use client";

import Link from "next/link";
import { DragEvent, FormEvent, useEffect, useRef, useState } from "react";
import {
  Check,
  FileArchive,
  GitBranch,
  TriangleAlert,
  Upload,
  X,
} from "lucide-react";
import { Button, buttonClasses } from "@/components/ui/Button";
import { templatesApi } from "@/lib/api/templates";
import {
  GITHUB_STAGES,
  UPLOAD_STAGES,
  UploadFailure,
  checkFile,
  describeFailure,
  describeJobFailure,
  parseRepository,
} from "@/lib/templateUpload";
import { cn } from "@/lib/utils";
import type { TemplateImportJobResponse, TemplateIssue } from "@/types/api";

const POLL_MS = 1500;

type Mode = "zip" | "github";

interface Outcome {
  templateId: string;
  summary: string;
  warnings: TemplateIssue[];
}

type DockState =
  | { kind: "idle" }
  | { kind: "checking"; label: string; queued?: boolean }
  | { kind: "failed"; label: string; failure: UploadFailure }
  | { kind: "done"; label: string; outcome: Outcome };

function jobOutcome(job: TemplateImportJobResponse): Outcome {
  const where = `${job.repository}${job.commitSha ? ` at ${job.commitSha.slice(0, 7)}` : ""}`;
  return {
    templateId: job.templateId ?? "",
    summary: job.unchanged
      ? `Version ${job.version} from ${where} is already here, nothing changed.`
      : `Version ${job.version} from ${where} saved as a draft.`,
    warnings: job.issues,
  };
}

export function TemplateDock({
  workspaceId,
  workspaceName,
  onImported,
}: {
  workspaceId: string;
  workspaceName: string;
  onImported: () => void;
}) {
  const [mode, setMode] = useState<Mode>("zip");
  const [state, setState] = useState<DockState>({ kind: "idle" });
  const [over, setOver] = useState(false);
  const [repository, setRepository] = useState("");
  const [ref, setRef] = useState("");
  const [folder, setFolder] = useState("");
  const polling = useRef<ReturnType<typeof setTimeout> | null>(null);
  const busy = state.kind === "checking";
  const stages = mode === "github" ? GITHUB_STAGES : UPLOAD_STAGES;

  useEffect(
    () => () => {
      if (polling.current) clearTimeout(polling.current);
    },
    [],
  );

  const switchMode = (next: Mode) => {
    if (busy || next === mode) return;
    setMode(next);
    setState({ kind: "idle" });
  };

  const send = async (file: File) => {
    const invalid = checkFile(file);
    if (invalid) {
      setState({
        kind: "failed",
        label: file.name,
        failure: { stage: "unpack", message: invalid, problems: [] },
      });
      return;
    }
    setState({ kind: "checking", label: file.name });
    try {
      const r = await templatesApi.upload(workspaceId, file);
      setState({
        kind: "done",
        label: file.name,
        outcome: {
          templateId: r.template.id,
          summary: r.unchanged
            ? `${r.template.name} ${r.version.version} is already here, nothing changed.`
            : r.createdTemplate
              ? `${r.template.name} ${r.version.version} saved as a draft of a new template.`
              : `${r.template.name} ${r.version.version} saved as a new draft.`,
          warnings: r.warnings,
        },
      });
      onImported();
    } catch (err) {
      setState({
        kind: "failed",
        label: file.name,
        failure: describeFailure(err),
      });
    }
  };

  const watch = (job: TemplateImportJobResponse) => {
    const label = job.repository;
    if (job.status === "SUCCEEDED") {
      setState({ kind: "done", label, outcome: jobOutcome(job) });
      onImported();
      return;
    }
    if (job.status === "FAILED") {
      setState({ kind: "failed", label, failure: describeJobFailure(job) });
      return;
    }
    setState({ kind: "checking", label, queued: job.status === "PENDING" });
    polling.current = setTimeout(() => {
      templatesApi
        .importStatus(workspaceId, job.id)
        .then(watch)
        .catch((err) =>
          setState({ kind: "failed", label, failure: describeFailure(err) }),
        );
    }, POLL_MS);
  };

  const startImport = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const parsed = parseRepository(repository);
    if (!parsed) {
      setState({
        kind: "failed",
        label: repository,
        failure: {
          stage: "fetch",
          message: "Use owner/repository or a github.com link",
          problems: [],
        },
      });
      return;
    }
    const request = {
      repository: parsed.repository,
      ref: ref.trim() || parsed.ref,
      path: folder.trim() || parsed.path,
    };
    setState({ kind: "checking", label: parsed.repository, queued: true });
    try {
      watch(await templatesApi.importFromGithub(workspaceId, request));
    } catch (err) {
      setState({
        kind: "failed",
        label: parsed.repository,
        failure: describeFailure(err),
      });
    }
  };

  const onDrop = (e: DragEvent<HTMLElement>) => {
    e.preventDefault();
    setOver(false);
    const file = e.dataTransfer.files?.[0];
    if (file && !busy) void send(file);
  };

  const failedAt =
    state.kind === "failed"
      ? stages.findIndex((s) => s.id === state.failure.stage)
      : -1;

  return (
    <section
      aria-labelledby="dock-title"
      className="overflow-hidden rounded-lg border border-line bg-panel"
    >
      <div className="grid gap-0 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.35fr)]">
        <div
          onDragOver={(e) => {
            if (mode !== "zip") return;
            e.preventDefault();
            setOver(true);
          }}
          onDragLeave={() => setOver(false)}
          onDrop={onDrop}
          className={cn(
            "sheet relative flex flex-col gap-5 border-b border-line p-6 lg:border-b-0 lg:border-r",
            over && "outline-2 -outline-offset-8 outline-dashed outline-cyan",
          )}
        >
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2
              id="dock-title"
              className="font-condensed text-2xl font-bold leading-none text-ink"
            >
              Add a template
            </h2>
            <div
              role="radiogroup"
              aria-label="Source"
              className="flex rounded-[5px] border border-line bg-panel p-0.5"
            >
              {(
                [
                  ["zip", "Zip file", FileArchive],
                  ["github", "GitHub", GitBranch],
                ] as const
              ).map(([id, label, Icon]) => (
                <button
                  key={id}
                  type="button"
                  role="radio"
                  aria-checked={mode === id}
                  disabled={busy}
                  onClick={() => switchMode(id)}
                  className={cn(
                    "flex h-7 items-center gap-1.5 rounded-[3px] px-2.5 text-xs font-medium",
                    mode === id
                      ? "bg-ink text-canvas"
                      : "text-ink-2 hover:text-ink",
                  )}
                >
                  <Icon className="size-3.5" />
                  {label}
                </button>
              ))}
            </div>
          </div>

          {mode === "zip" ? (
            <label
              className={cn(
                "flex flex-1 cursor-pointer flex-col justify-between gap-6",
                busy && "cursor-progress",
              )}
            >
              <p className="max-w-sm text-sm text-ink-2">
                Drop a zip with{" "}
                <code className="font-mono text-[13px]">template.yaml</code> at
                its top. It lands in {workspaceName} as a private draft.
              </p>
              <span className="flex items-center gap-3">
                <span className={buttonClasses("primary", "md")}>
                  <Upload className="size-4" />
                  {busy ? "Checking" : "Choose zip"}
                </span>
                <span className="truncate text-xs text-ink-3">
                  {state.kind === "idle" ? "or drag it here" : state.label}
                </span>
              </span>
              <input
                type="file"
                accept=".zip,application/zip"
                className="sr-only"
                disabled={busy}
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  e.target.value = "";
                  if (file) void send(file);
                }}
              />
            </label>
          ) : (
            <form onSubmit={startImport} className="space-y-3">
              <p className="max-w-sm text-sm text-ink-2">
                Import a folder from a repository the {workspaceName} GitHub app
                can read. Paste a link to the folder or fill in the parts.
              </p>
              <input
                required
                aria-label="Repository"
                placeholder="acme/templates or a github.com link"
                value={repository}
                onChange={(e) => setRepository(e.target.value)}
                className="h-9 w-full rounded-[5px] border border-line bg-panel px-3 font-mono text-[13px] text-ink placeholder:font-sans placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
              />
              <div className="grid grid-cols-2 gap-2">
                <input
                  aria-label="Branch, tag or commit"
                  placeholder="Default branch"
                  value={ref}
                  onChange={(e) => setRef(e.target.value)}
                  className="h-9 rounded-[5px] border border-line bg-panel px-3 font-mono text-[13px] text-ink placeholder:font-sans placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
                />
                <input
                  aria-label="Folder"
                  placeholder="Repository root"
                  value={folder}
                  onChange={(e) => setFolder(e.target.value)}
                  className="h-9 rounded-[5px] border border-line bg-panel px-3 font-mono text-[13px] text-ink placeholder:font-sans placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
                />
              </div>
              <Button type="submit" disabled={busy}>
                <GitBranch className="size-4" />
                {busy ? "Importing" : "Import"}
              </Button>
            </form>
          )}
        </div>

        <div className="p-6">
          <ol
            className={cn(
              "grid gap-0",
              stages.length === 5 ? "grid-cols-5" : "grid-cols-4",
            )}
            aria-label="Checks"
          >
            {stages.map((stage, i) => {
              const status =
                state.kind === "done"
                  ? "ok"
                  : state.kind === "failed"
                    ? i < failedAt
                      ? "ok"
                      : i === failedAt
                        ? "bad"
                        : "skipped"
                    : state.kind === "checking"
                      ? "running"
                      : "idle";
              return (
                <li key={stage.id} className="relative min-w-0 pr-2">
                  <div className="flex items-center">
                    <span
                      className={cn(
                        "z-10 grid size-7 shrink-0 place-items-center rounded-full border text-xs font-semibold tabular",
                        status === "ok" && "border-ok bg-ok-wash text-ok",
                        status === "bad" && "border-bad bg-bad-wash text-bad",
                        status === "running" &&
                          "border-signal bg-panel text-signal-text",
                        (status === "idle" || status === "skipped") &&
                          "border-line-strong bg-panel text-ink-3",
                      )}
                    >
                      {status === "ok" ? (
                        <Check className="size-3.5" />
                      ) : status === "bad" ? (
                        <X className="size-3.5" />
                      ) : (
                        i + 1
                      )}
                    </span>
                    {i < stages.length - 1 && (
                      <span
                        aria-hidden
                        className={cn(
                          "h-0.5 flex-1",
                          status === "ok" && "bg-ok",
                          status === "running" && "tracing",
                          status !== "ok" && status !== "running" && "bg-line",
                        )}
                      />
                    )}
                  </div>
                  <p
                    className={cn(
                      "mt-2 text-sm font-medium leading-tight",
                      status === "skipped" ? "text-ink-3" : "text-ink",
                    )}
                  >
                    {stage.label}
                  </p>
                  <p className="hidden text-xs text-ink-3 sm:block">
                    {stage.detail}
                  </p>
                </li>
              );
            })}
          </ol>

          <div role="status" aria-live="polite" className="mt-5">
            {state.kind === "checking" && (
              <p className="text-sm text-ink-2">
                {mode === "github"
                  ? state.queued
                    ? "Queued. The import starts in a moment."
                    : "Downloading and checking. You can leave this page; the draft appears when it is done."
                  : "Unpacking and rendering every profile. This takes a few seconds."}
              </p>
            )}
            {state.kind === "failed" && (
              <FailureReport failure={state.failure} />
            )}
            {state.kind === "done" && <SuccessReport outcome={state.outcome} />}
          </div>
        </div>
      </div>
    </section>
  );
}

function FailureReport({ failure }: { failure: UploadFailure }) {
  return (
    <div className="space-y-2">
      <p className="text-sm font-medium text-bad">{failure.message}</p>
      {failure.problems.length > 0 && (
        <ul className="max-h-56 divide-y divide-line overflow-auto rounded-md border border-line">
          {failure.problems.map((p) => (
            <li
              key={p.path}
              className="grid gap-0.5 px-3 py-2 text-sm sm:grid-cols-[12rem_1fr] sm:gap-3"
            >
              <span className="truncate font-mono text-[13px] text-ink">
                {p.path}
              </span>
              <span className="text-ink-2">{p.message}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function SuccessReport({ outcome }: { outcome: Outcome }) {
  return (
    <div className="space-y-3">
      <p className="flex flex-wrap items-center gap-2 text-sm text-ink">
        <FileArchive className="size-4 text-ok" />
        {outcome.summary}
        {outcome.templateId && (
          <Link
            href={`/templates/${outcome.templateId}`}
            className="font-medium text-cyan hover:underline"
          >
            Review and publish
          </Link>
        )}
      </p>
      {outcome.warnings.length > 0 && (
        <ul className="space-y-1 text-sm">
          {outcome.warnings.map((w) => (
            <li
              key={`${w.path}:${w.message}`}
              className="flex gap-2 text-ink-2"
            >
              <TriangleAlert className="mt-0.5 size-3.5 shrink-0 text-warn" />
              <span>
                <span className="font-mono text-[13px] text-ink">{w.path}</span>{" "}
                {w.message}
              </span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
