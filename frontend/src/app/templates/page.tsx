"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useState } from "react";
import { Search } from "lucide-react";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { EmptyState } from "@/components/common/EmptyState";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { Button } from "@/components/ui/Button";
import { StackMark } from "@/components/services/StackMark";
import { TemplateDock } from "@/components/templates/TemplateDock";
import { TemplateTags } from "@/components/templates/TemplateTags";
import { useAuth } from "@/context/AuthContext";
import { useWorkspace } from "@/context/WorkspaceContext";
import { templatesApi } from "@/lib/api/templates";
import { cn } from "@/lib/utils";
import { hasRole } from "@/lib/workspaceRoles";
import type { AppTemplateResponse, TemplateScope } from "@/types/api";

const TABS: { id: Exclude<TemplateScope, "ALL">; label: string }[] = [
  { id: "WORKSPACE", label: "This workspace" },
  { id: "PUBLIC", label: "Catalog" },
];

export default function TemplatesPage() {
  const { user } = useAuth();
  const { activeWorkspace } = useWorkspace();
  const [tab, setTab] = useState<Exclude<TemplateScope, "ALL">>("WORKSPACE");
  const [templates, setTemplates] = useState<AppTemplateResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<Error | null>(null);
  const [search, setSearch] = useState("");
  const [reload, setReload] = useState(0);
  const canUpload = hasRole(activeWorkspace, "ADMIN");
  const workspaceId = activeWorkspace?.id;

  useEffect(() => {
    if (!workspaceId) return;
    let cancelled = false;
    templatesApi
      .list(0, 100, workspaceId, tab)
      .then((page) => {
        if (cancelled) return;
        setTemplates(page.content);
        setError(null);
      })
      .catch((err) => {
        if (!cancelled)
          setError(err instanceof Error ? err : new Error(String(err)));
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [workspaceId, tab, reload]);

  const visible = useMemo(() => {
    const q = search.trim().toLowerCase();
    if (!q) return templates;
    return templates.filter((t) =>
      [t.name, t.description, t.language, t.framework, t.buildTool]
        .filter(Boolean)
        .some((v) => String(v).toLowerCase().includes(q)),
    );
  }, [templates, search]);

  const switchTab = (next: typeof tab) => {
    if (next === tab) return;
    setLoading(true);
    setTemplates([]);
    setTab(next);
  };

  return (
    <Page>
      <PageHeader
        title="Templates"
        description="The starting points for every service. Upload your team's own, test them, and publish when they are ready."
      />

      {canUpload && activeWorkspace && (
        <div className="mb-10">
          <TemplateDock
            workspaceId={activeWorkspace.id}
            workspaceName={activeWorkspace.name}
            onUploaded={() => {
              if (tab === "WORKSPACE") setReload((n) => n + 1);
            }}
          />
        </div>
      )}

      {user?.role === "ADMIN" && <ReviewQueue />}

      <div className="mb-5 flex flex-col gap-3 md:flex-row md:items-center md:justify-between">
        <div role="tablist" aria-label="Template scope" className="flex gap-1">
          {TABS.map((t) => (
            <button
              key={t.id}
              type="button"
              role="tab"
              aria-selected={tab === t.id}
              onClick={() => switchTab(t.id)}
              className={cn(
                "h-9 rounded-[5px] px-3.5 text-sm font-medium",
                tab === t.id
                  ? "bg-ink text-canvas"
                  : "text-ink-2 hover:bg-raised hover:text-ink",
              )}
            >
              {t.label}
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
            aria-label="Search templates"
            placeholder="Search by name or stack"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="h-9 w-full rounded-[5px] border border-line bg-panel pl-9 pr-3 text-sm text-ink placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
          />
        </div>
      </div>

      <ErrorAlert error={error} className="mb-4" />

      {loading ? (
        <CatalogSkeleton />
      ) : templates.length === 0 && !error ? (
        <EmptyState
          title={
            tab === "WORKSPACE"
              ? "No templates of your own yet"
              : "The catalog is empty"
          }
          description={
            tab === "WORKSPACE"
              ? canUpload
                ? "Upload a zip above. Once published, everyone in this workspace can create services from it."
                : "Workspace admins can upload templates. Until then, pick one from the catalog."
              : "An admin has to sync the built-in templates first."
          }
        />
      ) : visible.length === 0 ? (
        <p className="rounded-lg border border-dashed border-line px-6 py-10 text-center text-sm text-ink-2">
          No templates match “{search}”.
        </p>
      ) : (
        <ul className="grid gap-px overflow-hidden rounded-lg border border-line bg-line sm:grid-cols-2 xl:grid-cols-3">
          {visible.map((t) => (
            <li
              key={t.id}
              className="group relative bg-panel p-5 hover:bg-raised/50"
            >
              <div className="flex items-start gap-3.5">
                <StackMark logo={t.logo} name={t.name} />
                <div className="min-w-0 flex-1">
                  <Link
                    href={`/templates/${t.id}`}
                    className="font-condensed text-xl font-bold leading-tight text-ink after:absolute after:inset-0 after:content-[''] group-hover:text-cyan"
                  >
                    {t.name}
                  </Link>
                  <p className="mt-1 line-clamp-2 min-h-10 text-sm text-ink-2">
                    {t.description || "No description"}
                  </p>
                </div>
              </div>
              <TemplateTags template={t} className="mt-4" />
            </li>
          ))}
        </ul>
      )}
    </Page>
  );
}

function ReviewQueue() {
  const [items, setItems] = useState<AppTemplateResponse[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<Error | null>(null);

  const load = useCallback(() => {
    templatesApi
      .awaitingReview()
      .then((page) => setItems(page.content))
      .catch((err) =>
        setError(err instanceof Error ? err : new Error(String(err))),
      );
  }, []);

  useEffect(load, [load]);

  const decide = async (id: string, approve: boolean) => {
    setBusy(id);
    setError(null);
    try {
      await templatesApi.review(id, approve);
      setItems((all) => all.filter((t) => t.id !== id));
    } catch (err) {
      setError(err instanceof Error ? err : new Error(String(err)));
    } finally {
      setBusy(null);
    }
  };

  if (items.length === 0 && !error) return null;
  return (
    <section
      aria-labelledby="review-title"
      className="mb-10 rounded-lg border border-warn/40 border-l-4 border-l-warn bg-warn-wash/50 p-5"
    >
      <h2
        id="review-title"
        className="font-condensed text-xl font-bold text-ink"
      >
        Waiting for review
      </h2>
      <p className="mb-4 text-sm text-ink-2">
        These workspaces asked to share a template with everyone. Approving adds
        it to the catalog; rejecting keeps it private to its workspace.
      </p>
      <ErrorAlert error={error} className="mb-3" />
      <ul className="divide-y divide-line rounded-md border border-line bg-panel">
        {items.map((t) => (
          <li
            key={t.id}
            className="flex flex-wrap items-center gap-3 px-4 py-3"
          >
            <StackMark logo={t.logo} name={t.name} size="sm" />
            <Link
              href={`/templates/${t.id}`}
              className="min-w-0 flex-1 truncate font-medium text-ink hover:text-cyan"
            >
              {t.name}
            </Link>
            <Button
              size="sm"
              variant="outline"
              disabled={busy === t.id}
              onClick={() => decide(t.id, false)}
            >
              Keep private
            </Button>
            <Button
              size="sm"
              disabled={busy === t.id}
              onClick={() => decide(t.id, true)}
            >
              Approve
            </Button>
          </li>
        ))}
      </ul>
    </section>
  );
}

function CatalogSkeleton() {
  return (
    <div
      aria-busy
      aria-label="Loading templates"
      className="grid gap-px overflow-hidden rounded-lg border border-line bg-line sm:grid-cols-2 xl:grid-cols-3"
    >
      {[0, 1, 2].map((i) => (
        <div key={i} className="flex gap-3.5 bg-panel p-5">
          <div className="size-10 rounded-md bg-raised motion-safe:animate-pulse" />
          <div className="flex-1 space-y-2">
            <div className="h-5 w-32 rounded bg-raised motion-safe:animate-pulse" />
            <div className="h-4 w-full rounded bg-raised motion-safe:animate-pulse" />
          </div>
        </div>
      ))}
    </div>
  );
}
