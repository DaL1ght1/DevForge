"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { ExternalLink, Plus, RefreshCw, Search } from "lucide-react";
import { servicesApi } from "@/lib/api/services";
import { AppServiceResponse } from "@/types/api";
import { useAuth } from "@/context/AuthContext";
import { useWorkspace } from "@/context/WorkspaceContext";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { Button, buttonClasses } from "@/components/ui/Button";
import { StatusMark } from "@/components/services/StatusMark";
import { statusInfo, templateKey, StatusTone } from "@/lib/applicationStatus";
import { cn } from "@/lib/utils";

type Filter = "all" | StatusTone;

const FILTERS: { id: Filter; label: string }[] = [
  { id: "all", label: "All" },
  { id: "live", label: "On GitHub" },
  { id: "working", label: "In progress" },
  { id: "failed", label: "Failed" },
];

const dateFormat = new Intl.DateTimeFormat(undefined, {
  day: "numeric",
  month: "short",
  year: "numeric",
});

function repoPath(url?: string) {
  if (!url) return null;
  return url
    .replace(/^https?:\/\/(www\.)?github\.com\//, "")
    .replace(/\.git$/, "");
}

export default function ServicesPage() {
  const { user, isLoading: authLoading } = useAuth();
  const { activeWorkspace } = useWorkspace();
  const workspaceId = activeWorkspace?.id;
  const [services, setServices] = useState<AppServiceResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<Error | null>(null);
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState<Filter>("all");

  const load = useCallback(async () => {
    if (!workspaceId) return;
    setLoading(true);
    try {
      const page = await servicesApi.list(0, 100, workspaceId);
      setServices(page.content || []);
      setError(null);
    } catch (err) {
      setError(
        err instanceof Error ? err : new Error("Could not load services"),
      );
    } finally {
      setLoading(false);
    }
  }, [workspaceId]);

  useEffect(() => {
    if (authLoading || !user || !workspaceId) return;
    queueMicrotask(load);
  }, [authLoading, user, workspaceId, load]);

  const counts = useMemo(() => {
    const c: Record<Filter, number> = {
      all: services.length,
      live: 0,
      working: 0,
      failed: 0,
      idle: 0,
    };
    for (const s of services) c[statusInfo(s.status).tone] += 1;
    return c;
  }, [services]);

  const visible = useMemo(() => {
    const q = search.trim().toLowerCase();
    return services.filter((s) => {
      const matchesFilter =
        filter === "all" || statusInfo(s.status).tone === filter;
      const matchesSearch =
        !q ||
        s.name.toLowerCase().includes(q) ||
        (s.description || "").toLowerCase().includes(q);
      return matchesFilter && matchesSearch;
    });
  }, [services, search, filter]);

  return (
    <Page>
      <PageHeader
        title="Services"
        description={
          activeWorkspace ? (
            <>
              Repositories generated in{" "}
              <strong className="font-semibold text-ink">
                {activeWorkspace.name}
              </strong>
              .
            </>
          ) : null
        }
        actions={
          <>
            <Button
              variant="ghost"
              size="sm"
              onClick={load}
              disabled={loading}
              aria-label="Refresh"
            >
              <RefreshCw className={cn("size-4", loading && "animate-spin")} />
            </Button>
          </>
        }
      />

      <div className="mb-4 flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
        <div
          role="group"
          aria-label="Filter by status"
          className="flex flex-wrap gap-1.5"
        >
          {FILTERS.map((f) => (
            <button
              key={f.id}
              type="button"
              aria-pressed={filter === f.id}
              onClick={() => setFilter(f.id)}
              className={cn(
                "inline-flex h-8 items-center gap-2 rounded-full border px-3.5 text-sm transition-colors",
                filter === f.id
                  ? "border-ink bg-ink text-canvas"
                  : "border-line text-ink-2 hover:border-line-strong hover:text-ink",
              )}
            >
              {f.label}
              <span
                className={cn(
                  "tabular text-xs",
                  filter === f.id ? "opacity-70" : "text-ink-3",
                )}
              >
                {counts[f.id]}
              </span>
            </button>
          ))}
        </div>
        <div className="relative md:w-72">
          <Search
            aria-hidden
            className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-ink-3"
          />
          <input
            type="search"
            aria-label="Search services"
            placeholder="Search by name or description"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="h-9 w-full rounded-[5px] border border-line bg-panel pl-9 pr-3 text-sm text-ink placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
          />
        </div>
      </div>

      <ErrorAlert error={error} className="mb-4" />

      {loading && services.length === 0 ? (
        <RegisterSkeleton />
      ) : services.length === 0 && !error ? (
        <EmptyState
          title="No services yet"
          description="Choose a template, set its options, and DevForge pushes a ready-to-run repository to your GitHub account."
          action={
            <Link
              href="/services/new"
              className={buttonClasses("primary", "md")}
            >
              <Plus className="size-4" />
              New service
            </Link>
          }
        />
      ) : visible.length === 0 ? (
        <p className="rounded-lg border border-dashed border-line px-6 py-10 text-center text-sm text-ink-2">
          No services match these filters.{" "}
          <button
            type="button"
            className="font-medium text-cyan hover:underline"
            onClick={() => {
              setFilter("all");
              setSearch("");
            }}
          >
            Clear filters
          </button>
        </p>
      ) : (
        <ol className="overflow-hidden rounded-lg border border-line bg-panel">
          <li
            aria-hidden
            className="hidden grid-cols-[minmax(0,2.2fr)_minmax(0,1.3fr)_minmax(0,1fr)_7.5rem] gap-6 border-b border-line bg-raised/60 px-5 py-2.5 text-xs font-medium text-ink-3 md:grid"
          >
            <span>Service</span>
            <span>Template</span>
            <span>Status</span>
            <span className="text-right">Created</span>
          </li>
          {visible.map((s) => {
            const repo = repoPath(s.repositoryUrl);
            const key = templateKey(s.templateVersion?.sourcePath);
            return (
              <li
                key={s.id}
                className="group relative border-b border-line last:border-b-0 hover:bg-raised/50"
              >
                <div className="grid gap-x-6 gap-y-2 px-5 py-4 md:grid-cols-[minmax(0,2.2fr)_minmax(0,1.3fr)_minmax(0,1fr)_7.5rem] md:items-center">
                  <div className="min-w-0">
                    <Link
                      href={`/services/${s.id}`}
                      className="font-condensed text-xl font-bold leading-tight text-ink after:absolute after:inset-0 after:content-[''] group-hover:text-cyan"
                    >
                      {s.name}
                    </Link>
                    <p className="truncate text-sm text-ink-2">
                      {s.description || (repo ? null : "No description")}
                      {repo && !s.description && (
                        <span className="font-mono text-[13px] text-ink-3">
                          {repo}
                        </span>
                      )}
                    </p>
                  </div>
                  <div className="min-w-0 text-sm">
                    <span className="block truncate font-mono text-[13px] text-ink">
                      {key ?? "Unknown template"}
                    </span>
                    {s.templateVersion?.version && (
                      <span className="text-xs text-ink-3">
                        version {s.templateVersion.version}
                      </span>
                    )}
                  </div>
                  <div className="flex items-center gap-3">
                    <StatusMark status={s.status} />
                    {s.repositoryUrl && (
                      <a
                        href={s.repositoryUrl}
                        target="_blank"
                        rel="noreferrer"
                        aria-label={`Open ${s.name} on GitHub`}
                        className="relative z-10 rounded p-1 text-ink-3 hover:bg-panel hover:text-cyan"
                      >
                        <ExternalLink className="size-3.5" />
                      </a>
                    )}
                  </div>
                  <time
                    dateTime={s.createdAt}
                    className="tabular text-sm text-ink-3 md:text-right"
                  >
                    {dateFormat.format(new Date(s.createdAt))}
                  </time>
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </Page>
  );
}

function RegisterSkeleton() {
  return (
    <div
      aria-busy
      aria-label="Loading services"
      className="overflow-hidden rounded-lg border border-line bg-panel"
    >
      {[0, 1, 2].map((i) => (
        <div
          key={i}
          className="flex items-center gap-6 border-b border-line px-5 py-5 last:border-b-0"
        >
          <div className="h-5 w-40 rounded bg-raised motion-safe:animate-pulse" />
          <div className="h-4 w-28 rounded bg-raised motion-safe:animate-pulse" />
          <div className="ml-auto h-4 w-20 rounded bg-raised motion-safe:animate-pulse" />
        </div>
      ))}
    </div>
  );
}
