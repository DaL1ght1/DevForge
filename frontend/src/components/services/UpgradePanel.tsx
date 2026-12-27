"use client";

import { useEffect, useMemo, useState } from "react";
import { ArrowUpCircle, FileCode2, Loader2 } from "lucide-react";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { Button } from "@/components/ui/Button";
import { servicesApi } from "@/lib/api/services";
import { formatBytes } from "@/lib/previewTree";
import { DiffLine, diffLines, hunks } from "@/lib/textDiff";
import { cn } from "@/lib/utils";
import type {
  FileChangeKind,
  PreviewFileResponse,
  UpgradeDiff,
  UpgradeFileChange,
  UpgradeStatus,
} from "@/types/api";

const MARK: Record<
  FileChangeKind,
  { sign: string; className: string; label: string }
> = {
  ADDED: { sign: "+", className: "text-ok", label: "added" },
  REMOVED: { sign: "−", className: "text-bad", label: "removed" },
  MODIFIED: { sign: "~", className: "text-warn", label: "changed" },
};

function asError(err: unknown): Error {
  return err instanceof Error ? err : new Error(String(err));
}

export function UpgradePanel({
  serviceId,
  templateName,
}: {
  serviceId: string;
  templateName: string;
}) {
  const [status, setStatus] = useState<UpgradeStatus | null>(null);
  const [diff, setDiff] = useState<UpgradeDiff | null>(null);
  const [comparing, setComparing] = useState(false);
  const [error, setError] = useState<Error | null>(null);

  useEffect(() => {
    let cancelled = false;
    servicesApi
      .upgradeStatus(serviceId)
      .then((s) => {
        if (!cancelled) setStatus(s);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [serviceId]);

  if (!status?.available) return null;

  const compare = async () => {
    setComparing(true);
    setError(null);
    try {
      setDiff(await servicesApi.upgradeDiff(serviceId));
    } catch (err) {
      setError(asError(err));
    } finally {
      setComparing(false);
    }
  };

  return (
    <section
      aria-labelledby="upgrade-title"
      className="mb-8 overflow-hidden rounded-lg border border-line border-l-4 border-l-signal bg-panel"
    >
      <div className="flex flex-col gap-4 p-5 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex items-start gap-3">
          <ArrowUpCircle className="mt-0.5 size-5 shrink-0 text-signal-text" />
          <div>
            <h2 id="upgrade-title" className="font-medium text-ink">
              {templateName} {status.latestVersion} is available
            </h2>
            <p className="text-sm text-ink-2">
              This service was generated from version {status.currentVersion}.{" "}
              {status.comparable
                ? "Compare the files each version generates with this service's options."
                : "DevForge does not know which options it was created with, so it cannot compare the files."}
            </p>
          </div>
        </div>
        {status.comparable && !diff && (
          <Button variant="outline" disabled={comparing} onClick={compare}>
            {comparing ? (
              <>
                <Loader2 className="size-4 animate-spin" /> Rendering both
                versions
              </>
            ) : (
              "Compare versions"
            )}
          </Button>
        )}
      </div>
      {error && <ErrorAlert error={error} className="mx-5 mb-5" />}
      {diff && <DiffView diff={diff} />}
    </section>
  );
}

function DiffView({ diff }: { diff: UpgradeDiff }) {
  const [selected, setSelected] = useState<string | null>(
    diff.changes[0]?.path ?? null,
  );
  const change = diff.changes.find((c) => c.path === selected) ?? null;
  const counts = useMemo(() => {
    const c = { ADDED: 0, REMOVED: 0, MODIFIED: 0 };
    diff.changes.forEach((f) => c[f.change]++);
    return c;
  }, [diff]);

  if (diff.changes.length === 0) {
    return (
      <p className="border-t border-line px-5 py-4 text-sm text-ink-2">
        Both versions generate the same files for this service. Nothing to
        update.
      </p>
    );
  }

  return (
    <div className="border-t border-line">
      <p className="tabular flex flex-wrap gap-x-4 gap-y-1 px-5 py-3 text-sm text-ink-2">
        <span>
          {diff.fromVersion} to {diff.toVersion}
        </span>
        <span className="text-ok">{counts.ADDED} added</span>
        <span className="text-warn">{counts.MODIFIED} changed</span>
        <span className="text-bad">{counts.REMOVED} removed</span>
        <span className="text-ink-3">{diff.unchanged} unchanged</span>
      </p>
      <div className="grid border-t border-line lg:grid-cols-[18rem_minmax(0,1fr)]">
        <ul className="max-h-[28rem] overflow-auto border-b border-line py-1 lg:border-b-0 lg:border-r">
          {diff.changes.map((f) => (
            <li key={f.path}>
              <button
                type="button"
                aria-current={f.path === selected}
                onClick={() => setSelected(f.path)}
                className={cn(
                  "flex w-full items-center gap-2 px-4 py-1.5 text-left font-mono text-[13px]",
                  f.path === selected
                    ? "bg-cyan-wash text-ink"
                    : "text-ink-2 hover:bg-raised",
                )}
              >
                <span
                  aria-label={MARK[f.change].label}
                  className={cn(
                    "w-3 shrink-0 text-center font-bold",
                    MARK[f.change].className,
                  )}
                >
                  {MARK[f.change].sign}
                </span>
                <span className="truncate">{f.path}</span>
              </button>
            </li>
          ))}
        </ul>
        <div className="min-w-0">
          {change && <FileDiff key={change.path} diff={diff} change={change} />}
        </div>
      </div>
    </div>
  );
}

interface Contents {
  before: PreviewFileResponse | null;
  after: PreviewFileResponse | null;
}

function FileDiff({
  diff,
  change,
}: {
  diff: UpgradeDiff;
  change: UpgradeFileChange;
}) {
  const [contents, setContents] = useState<Contents | null>(null);
  const [error, setError] = useState<Error | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    const load = (previewId: string, needed: boolean) =>
      needed
        ? servicesApi.previewFile(previewId, change.path, controller.signal)
        : Promise.resolve(null);
    Promise.all([
      load(diff.fromPreviewId, change.change !== "ADDED"),
      load(diff.toPreviewId, change.change !== "REMOVED"),
    ])
      .then(([before, after]) => setContents({ before, after }))
      .catch((err) => {
        if (!controller.signal.aborted) setError(asError(err));
      });
    return () => controller.abort();
  }, [diff, change]);

  const lines = useMemo(
    () =>
      contents
        ? diffLines(
            contents.before?.content ?? "",
            contents.after?.content ?? "",
          )
        : null,
    [contents],
  );

  const header = (
    <p className="flex items-center gap-2 border-b border-line px-4 py-2 text-xs text-ink-3">
      <FileCode2 className="size-3.5" />
      <span className="truncate font-mono text-ink">{change.path}</span>
      <span className="ml-auto shrink-0">{formatBytes(change.size)}</span>
    </p>
  );

  if (error) return <ErrorAlert error={error} className="m-4" />;
  if (!contents) {
    return (
      <>
        {header}
        <p className="flex items-center gap-2 p-4 text-sm text-ink-3">
          <Loader2 className="size-4 animate-spin" /> Loading file
        </p>
      </>
    );
  }
  const unreadable = [contents.before, contents.after].some(
    (f) => f && (f.binary || f.omitted || f.content == null),
  );
  if (unreadable || !lines) {
    return (
      <>
        {header}
        <p className="p-4 text-sm text-ink-2">
          {change.binary
            ? "Binary file; it changes in this update."
            : "This file is too large to compare here."}
        </p>
      </>
    );
  }
  return (
    <>
      {header}
      <div className="max-h-[28rem] overflow-auto">
        <table className="w-full border-collapse font-mono text-[12.5px] leading-5">
          <tbody>
            {hunks(lines).map((hunk, i) => (
              <Hunk key={i} lines={hunk.lines} skipped={hunk.skippedBefore} />
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

function Hunk({ lines, skipped }: { lines: DiffLine[]; skipped: number }) {
  return (
    <>
      {skipped > 0 && (
        <tr>
          <td
            colSpan={3}
            className="bg-raised/60 px-4 py-1 font-sans text-xs text-ink-3"
          >
            {skipped} unchanged {skipped === 1 ? "line" : "lines"}
          </td>
        </tr>
      )}
      {lines.map((line, i) => (
        <tr
          key={i}
          className={cn(
            line.kind === "add" && "bg-ok-wash",
            line.kind === "del" && "bg-bad-wash",
          )}
        >
          <td className="w-10 select-none px-2 text-right text-ink-3">
            {line.kind !== "add" ? line.oldNo : ""}
          </td>
          <td className="w-10 select-none px-2 text-right text-ink-3">
            {line.kind !== "del" ? line.newNo : ""}
          </td>
          <td className="whitespace-pre px-3 text-ink">
            <span
              aria-hidden
              className={cn(
                "mr-2 select-none",
                line.kind === "add"
                  ? "text-ok"
                  : line.kind === "del"
                    ? "text-bad"
                    : "text-transparent",
              )}
            >
              {line.kind === "add" ? "+" : line.kind === "del" ? "−" : " "}
            </span>
            {line.text}
          </td>
        </tr>
      ))}
    </>
  );
}
