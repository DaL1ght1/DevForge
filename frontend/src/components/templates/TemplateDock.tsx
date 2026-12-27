"use client";

import Link from "next/link";
import { DragEvent, useRef, useState } from "react";
import { Check, FileArchive, TriangleAlert, Upload, X } from "lucide-react";
import { buttonClasses } from "@/components/ui/Button";
import { templatesApi } from "@/lib/api/templates";
import {
  UPLOAD_STAGES,
  UploadFailure,
  checkFile,
  describeFailure,
} from "@/lib/templateUpload";
import { cn } from "@/lib/utils";
import type { TemplateUploadResponse } from "@/types/api";

type DockState =
  | { kind: "idle" }
  | { kind: "checking"; file: string }
  | { kind: "failed"; file: string; failure: UploadFailure }
  | { kind: "done"; file: string; result: TemplateUploadResponse };

export function TemplateDock({
  workspaceId,
  workspaceName,
  onUploaded,
}: {
  workspaceId: string;
  workspaceName: string;
  onUploaded: (result: TemplateUploadResponse) => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const [state, setState] = useState<DockState>({ kind: "idle" });
  const [over, setOver] = useState(false);

  const send = async (file: File) => {
    const invalid = checkFile(file);
    if (invalid) {
      setState({
        kind: "failed",
        file: file.name,
        failure: { stage: "unpack", message: invalid, problems: [] },
      });
      return;
    }
    setState({ kind: "checking", file: file.name });
    try {
      const result = await templatesApi.upload(workspaceId, file);
      setState({ kind: "done", file: file.name, result });
      onUploaded(result);
    } catch (err) {
      setState({
        kind: "failed",
        file: file.name,
        failure: describeFailure(err),
      });
    }
  };

  const onDrop = (e: DragEvent<HTMLLabelElement>) => {
    e.preventDefault();
    setOver(false);
    const file = e.dataTransfer.files?.[0];
    if (file && state.kind !== "checking") void send(file);
  };

  const failedAt =
    state.kind === "failed"
      ? UPLOAD_STAGES.findIndex((s) => s.id === state.failure.stage)
      : -1;

  return (
    <section
      aria-labelledby="dock-title"
      className="overflow-hidden rounded-lg border border-line bg-panel"
    >
      <div className="grid gap-0 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.35fr)]">
        <label
          onDragOver={(e) => {
            e.preventDefault();
            setOver(true);
          }}
          onDragLeave={() => setOver(false)}
          onDrop={onDrop}
          className={cn(
            "sheet relative flex cursor-pointer flex-col justify-between gap-6 border-b border-line p-6 lg:border-b-0 lg:border-r",
            over && "outline-2 -outline-offset-8 outline-dashed outline-cyan",
            state.kind === "checking" && "cursor-progress",
          )}
        >
          <div className="space-y-1.5">
            <h2
              id="dock-title"
              className="font-condensed text-2xl font-bold leading-none text-ink"
            >
              Upload a template
            </h2>
            <p className="max-w-sm text-sm text-ink-2">
              Drop a zip with{" "}
              <code className="font-mono text-[13px]">template.yaml</code> at
              its top. It lands in {workspaceName} as a private draft.
            </p>
          </div>
          <div className="flex items-center gap-3">
            <span className={buttonClasses("primary", "md")}>
              <Upload className="size-4" />
              {state.kind === "checking" ? "Checking" : "Choose zip"}
            </span>
            <span className="truncate text-xs text-ink-3">
              {state.kind === "idle" ? "or drag it here" : state.file}
            </span>
          </div>
          <input
            ref={input}
            type="file"
            accept=".zip,application/zip"
            className="sr-only"
            disabled={state.kind === "checking"}
            onChange={(e) => {
              const file = e.target.files?.[0];
              e.target.value = "";
              if (file) void send(file);
            }}
          />
        </label>

        <div className="p-6">
          <ol className="grid grid-cols-4 gap-0" aria-label="Upload checks">
            {UPLOAD_STAGES.map((stage, i) => {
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
                    {i < UPLOAD_STAGES.length - 1 && (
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
                Unpacking and rendering every profile. This takes a few seconds.
              </p>
            )}
            {state.kind === "failed" && (
              <FailureReport failure={state.failure} />
            )}
            {state.kind === "done" && <SuccessReport result={state.result} />}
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

function SuccessReport({ result }: { result: TemplateUploadResponse }) {
  const { template, version, unchanged, createdTemplate, warnings } = result;
  return (
    <div className="space-y-3">
      <p className="flex items-center gap-2 text-sm text-ink">
        <FileArchive className="size-4 text-ok" />
        {unchanged
          ? `${template.name} ${version.version} is already here, nothing changed.`
          : createdTemplate
            ? `${template.name} ${version.version} saved as a draft of a new template.`
            : `${template.name} ${version.version} saved as a new draft.`}
        <Link
          href={`/templates/${template.id}`}
          className="font-medium text-cyan hover:underline"
        >
          Review and publish
        </Link>
      </p>
      {warnings.length > 0 && (
        <ul className="space-y-1 text-sm">
          {warnings.map((w) => (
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
