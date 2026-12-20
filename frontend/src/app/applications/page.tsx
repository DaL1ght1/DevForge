"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ExternalLink, Plus } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { buttonClasses } from "@/components/ui/Button";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { StatusMark } from "@/components/services/StatusMark";
import { useAuth } from "@/context/AuthContext";
import { useWorkspace } from "@/context/WorkspaceContext";
import { applicationsApi } from "@/lib/api/applications";
import type { ApplicationResponse } from "@/types/api";

export default function ApplicationsPage() {
  const { user, isLoading: authLoading } = useAuth();
  const { activeWorkspace } = useWorkspace();
  const workspaceId = activeWorkspace?.id;
  const [result, setResult] = useState<{
    workspaceId: string;
    applications: ApplicationResponse[];
    error: string | null;
  } | null>(null);

  useEffect(() => {
    if (authLoading || !user || !workspaceId) return;
    let active = true;
    applicationsApi
      .list(0, 50, workspaceId)
      .then((page) => {
        if (active)
          setResult({
            workspaceId,
            applications: page.content || [],
            error: null,
          });
      })
      .catch((err: unknown) => {
        if (active)
          setResult({
            workspaceId,
            applications: [],
            error:
              err instanceof Error
                ? err.message
                : "Failed to load applications",
          });
      });
    return () => {
      active = false;
    };
  }, [authLoading, user, workspaceId]);

  const current = result?.workspaceId === workspaceId ? result : null;

  return (
    <Page>
      <PageHeader
        title="Applications"
        description="Several services generated into one repository, with a shared compose file and CI."
        actions={
          <Link href="/applications/new" className={buttonClasses("primary")}>
            <Plus className="size-4" />
            New application
          </Link>
        }
      />

      <ErrorAlert error={current?.error ?? null} className="mb-4" />

      {!current ? (
        <p role="status" className="text-sm text-ink-3">
          Loading applications
        </p>
      ) : current.applications.length === 0 && !current.error ? (
        <EmptyState
          title="No applications yet"
          description="An application puts several services in one repository, each in its own folder, with one compose file that starts them and their databases together."
          action={
            <Link href="/applications/new" className={buttonClasses("primary")}>
              <Plus className="size-4" />
              New application
            </Link>
          }
        />
      ) : (
        <ol className="overflow-hidden rounded-lg border border-line bg-panel">
          {current.applications.map((app) => (
            <li
              key={app.id}
              className="group relative border-b border-line px-5 py-4 last:border-b-0 hover:bg-raised/50"
            >
              <div className="flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
                <div className="min-w-0">
                  <Link
                    href={`/applications/${app.id}`}
                    className="font-condensed text-xl font-bold leading-tight text-ink after:absolute after:inset-0 after:content-[''] group-hover:text-cyan"
                  >
                    {app.name}
                  </Link>
                  {app.description && (
                    <p className="truncate text-sm text-ink-2">
                      {app.description}
                    </p>
                  )}
                  <ul
                    className="mt-2 flex flex-wrap gap-1.5"
                    aria-label="Services"
                  >
                    {app.services.map((s) => (
                      <li
                        key={s.id}
                        className="rounded-[4px] border border-line bg-canvas px-2 py-0.5 font-mono text-xs text-ink-2"
                      >
                        {s.name}
                        <span className="text-ink-3">:{s.port}</span>
                      </li>
                    ))}
                  </ul>
                </div>
                <div className="flex items-center gap-3">
                  <StatusMark status={app.status} />
                  {app.repositoryUrl && (
                    <a
                      href={app.repositoryUrl}
                      target="_blank"
                      rel="noreferrer"
                      aria-label={`Open ${app.name} on GitHub`}
                      className="relative z-10 rounded p-1 text-ink-3 hover:text-cyan"
                    >
                      <ExternalLink className="size-3.5" />
                    </a>
                  )}
                </div>
              </div>
            </li>
          ))}
        </ol>
      )}
    </Page>
  );
}
