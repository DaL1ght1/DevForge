"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { ArrowLeft, ExternalLink, Loader2 } from "lucide-react";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { buttonClasses } from "@/components/ui/Button";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { ProvisionLine } from "@/components/services/ProvisionLine";
import { StatusMark } from "@/components/services/StatusMark";
import { applicationsApi } from "@/lib/api/applications";
import { isInProgress } from "@/lib/applicationStatus";
import { LiveEvent, ProgressStage, useLiveEvents } from "@/lib/liveEvents";
import type { ApplicationResponse } from "@/types/api";

const POLL_MS = 3000;

export default function ApplicationDetailPage() {
  const { id } = useParams<{ id: string }>();
  const [state, setState] = useState<{
    id: string;
    app: ApplicationResponse | null;
    error: string | null;
  } | null>(null);

  const [tick, setTick] = useState(0);
  const [stage, setStage] = useState<ProgressStage | null>(null);

  useEffect(() => {
    let active = true;
    applicationsApi
      .getById(id)
      .then((app) => {
        if (active) setState({ id, app, error: null });
      })
      .catch((err: unknown) => {
        if (!active) return;
        setState({
          id,
          app: null,
          error:
            err instanceof Error ? err.message : "Failed to load application",
        });
      });
    return () => {
      active = false;
    };
  }, [id, tick]);

  const inProgress = !!state?.app && isInProgress(state.app.status);
  const onLiveEvent = useCallback((event: LiveEvent) => {
    if (event.stage === "UPDATED") setTick((t) => t + 1);
    else if (event.stage) setStage(event.stage);
  }, []);
  const { connected } = useLiveEvents(
    inProgress ? `/applications/${id}/events` : null,
    onLiveEvent,
  );

  useEffect(() => {
    if (!inProgress || connected) return;
    const timer = window.setInterval(() => setTick((t) => t + 1), POLL_MS);
    return () => window.clearInterval(timer);
  }, [inProgress, connected]);

  const current = state?.id === id ? state : null;
  const app = current?.app ?? null;

  return (
    <Page>
      {!app ? (
        <>
          <ErrorAlert error={current?.error ?? null} />
          {!current?.error && (
            <p
              role="status"
              className="flex items-center gap-2 text-sm text-ink-2"
            >
              <Loader2 className="size-4 animate-spin" /> Loading application
            </p>
          )}
        </>
      ) : (
        <>
          <PageHeader
            back={
              <Link
                href="/applications"
                className="inline-flex items-center gap-1.5 text-sm text-ink-2 hover:text-ink"
              >
                <ArrowLeft className="size-4" /> Applications
              </Link>
            }
            title={app.name}
            description={app.description}
            actions={
              app.repositoryUrl && (
                <a
                  href={app.repositoryUrl}
                  target="_blank"
                  rel="noreferrer"
                  className={buttonClasses("primary")}
                >
                  Open on GitHub
                  <ExternalLink className="size-4" />
                </a>
              )
            }
          />

          <section
            aria-label="Status"
            className="mb-8 rounded-lg border border-line bg-panel p-5 sm:p-6"
          >
            <StatusMark status={app.status} className="mb-5 text-base" />
            <ProvisionLine
              status={app.status}
              stage={inProgress ? stage : null}
            />
            {app.failureReason && (
              <div className="mt-5 rounded-md border-l-4 border-l-bad bg-bad-wash px-4 py-3 text-sm">
                <p className="font-semibold text-ink">What went wrong</p>
                <p className="mt-1 break-words font-mono text-[13px] text-ink-2">
                  {app.failureReason}
                </p>
              </div>
            )}
          </section>

          <section className="sheet overflow-hidden rounded-lg border border-line">
            <div className="flex flex-wrap items-end justify-between gap-3 p-5 sm:p-6">
              <h2 className="font-condensed text-2xl font-bold text-ink">
                Services
              </h2>
              <p className="text-sm text-ink-2">
                Start everything with{" "}
                <code className="rounded bg-canvas px-1.5 py-0.5 font-mono text-[13px] text-ink">
                  docker compose up --build
                </code>{" "}
                from the repository root.
              </p>
            </div>
            <div className="overflow-x-auto border-t-2 border-ink/80 bg-panel/85">
              <table className="w-full text-sm">
                <thead className="text-left text-xs text-ink-3">
                  <tr className="border-b border-line">
                    <th scope="col" className="px-5 py-2.5 font-medium">
                      Service
                    </th>
                    <th scope="col" className="px-5 py-2.5 font-medium">
                      Folder
                    </th>
                    <th scope="col" className="px-5 py-2.5 font-medium">
                      Port
                    </th>
                    <th scope="col" className="px-5 py-2.5 font-medium">
                      Template
                    </th>
                    <th scope="col" className="px-5 py-2.5 font-medium">
                      Status
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-line">
                  {app.services.map((s) => (
                    <tr key={s.id}>
                      <td className="px-5 py-3">
                        <Link
                          href={`/services/${s.id}`}
                          className="font-medium text-ink hover:text-cyan"
                        >
                          {s.name}
                        </Link>
                      </td>
                      <td className="px-5 py-3 font-mono text-[13px] text-ink-2">
                        {s.repositoryUrl ? (
                          <a
                            href={s.repositoryUrl}
                            target="_blank"
                            rel="noreferrer"
                            className="hover:text-cyan"
                          >
                            {s.path}
                          </a>
                        ) : (
                          s.path
                        )}
                      </td>
                      <td className="tabular px-5 py-3 font-mono text-[13px]">
                        {s.port}
                      </td>
                      <td className="px-5 py-3 text-ink-2">
                        {s.templateName}{" "}
                        <span className="text-ink-3">
                          version {s.templateVersion}
                        </span>
                      </td>
                      <td className="px-5 py-3">
                        <StatusMark status={s.status} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        </>
      )}
    </Page>
  );
}
