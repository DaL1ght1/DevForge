"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { ArrowLeft, GitBranch, Globe, Loader2, Lock, Plus } from "lucide-react";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { Badge } from "@/components/ui/Badge";
import { Button, buttonClasses } from "@/components/ui/Button";
import { StackMark } from "@/components/services/StackMark";
import { TemplateTags } from "@/components/templates/TemplateTags";
import { TestBench } from "@/components/templates/TestBench";
import { useWorkspace } from "@/context/WorkspaceContext";
import { templatesApi } from "@/lib/api/templates";
import { cn } from "@/lib/utils";
import { hasRole } from "@/lib/workspaceRoles";
import type { AppTemplateResponse, TemplateVersionResponse } from "@/types/api";

const dateFormat = new Intl.DateTimeFormat(undefined, {
  dateStyle: "medium",
  timeStyle: "short",
});

export default function TemplatePage() {
  const { id } = useParams<{ id: string }>();
  const { activeWorkspace, workspaces } = useWorkspace();
  const [template, setTemplate] = useState<AppTemplateResponse | null>(null);
  const [versions, setVersions] = useState<TemplateVersionResponse[]>([]);
  const [error, setError] = useState<Error | null>(null);
  const [actionError, setActionError] = useState<Error | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [benchId, setBenchId] = useState<string | null>(null);
  const [rendered, setRendered] = useState<Set<string>>(new Set());

  const [reload, setReload] = useState(0);

  useEffect(() => {
    let cancelled = false;
    Promise.all([templatesApi.get(id), templatesApi.versions(id)])
      .then(([t, v]) => {
        if (cancelled) return;
        setTemplate(t);
        setVersions(v);
        setError(null);
      })
      .catch((err) => {
        if (!cancelled)
          setError(err instanceof Error ? err : new Error(String(err)));
      });
    return () => {
      cancelled = true;
    };
  }, [id, reload]);

  const owner = template?.workspaceId
    ? workspaces.find((w) => w.id === template.workspaceId)
    : undefined;
  const canManage =
    !!template?.workspaceId &&
    activeWorkspace?.id === template.workspaceId &&
    hasRole(activeWorkspace, "ADMIN");
  const benchVersion =
    versions.find((v) => v.id === benchId) ??
    versions.find((v) => v.status === "DRAFT") ??
    versions.find((v) => v.active) ??
    versions[0];

  const act = async (key: string, run: () => Promise<unknown>) => {
    setBusy(key);
    setActionError(null);
    try {
      await run();
      setReload((n) => n + 1);
    } catch (err) {
      setActionError(err instanceof Error ? err : new Error(String(err)));
    } finally {
      setBusy(null);
    }
  };

  const back = (
    <Link
      href="/templates"
      className="inline-flex items-center gap-1.5 text-sm text-ink-2 hover:text-ink"
    >
      <ArrowLeft className="size-4" /> Templates
    </Link>
  );

  if (!template) {
    return (
      <Page>
        <PageHeader back={back} title="Template" />
        {error ? (
          <ErrorAlert error={error} />
        ) : (
          <p className="flex items-center gap-2 text-sm text-ink-3">
            <Loader2 className="size-4 animate-spin" /> Loading template
          </p>
        )}
      </Page>
    );
  }

  const published = versions.some((v) => v.status === "PUBLISHED");

  return (
    <Page>
      <PageHeader
        back={back}
        title={
          <span className="flex items-center gap-4">
            <StackMark logo={template.logo} name={template.name} />
            {template.name}
          </span>
        }
        description={template.description}
        actions={
          published && (
            <Link
              href="/services/new"
              className={buttonClasses("primary", "md")}
            >
              <Plus className="size-4" /> New service
            </Link>
          )
        }
      />
      <TemplateTags
        template={template}
        className={template.sourceRepo ? "-mt-4 mb-3" : "-mt-4 mb-8"}
      />
      {template.sourceRepo && (
        <p className="mb-8 flex items-center gap-2 text-sm text-ink-2">
          <GitBranch className="size-4 text-ink-3" />
          Imported from
          <a
            href={githubUrl(template)}
            target="_blank"
            rel="noreferrer"
            className="font-mono text-[13px] text-cyan hover:underline"
          >
            {template.sourceRepo}
            {template.sourcePath ? `/${template.sourcePath}` : ""}
          </a>
          {template.sourceRef && (
            <span className="font-mono text-[13px] text-ink-3">
              @{template.sourceRef}
            </span>
          )}
        </p>
      )}

      {!canManage && owner && hasRole(owner, "ADMIN") && (
        <p className="mb-6 rounded-md border-l-4 border-l-cyan bg-cyan-wash px-4 py-3 text-sm text-ink">
          This template belongs to {owner.name}. Switch to that workspace to
          publish versions or change who can use it.
        </p>
      )}

      <ErrorAlert error={actionError} className="mb-6" />

      {canManage && (
        <Visibility
          template={template}
          published={published}
          busy={busy === "visibility"}
          onChange={(visibility) =>
            act("visibility", () =>
              templatesApi.setVisibility(template.id, visibility),
            )
          }
        />
      )}

      <div className="grid gap-8 lg:grid-cols-[20rem_minmax(0,1fr)]">
        <section aria-labelledby="versions-title">
          <h2
            id="versions-title"
            className="mb-3 font-condensed text-xl font-bold text-ink"
          >
            Versions
          </h2>
          <ol className="relative space-y-0 border-l border-line pl-5">
            {versions.map((v) => {
              const selected = benchVersion?.id === v.id;
              return (
                <li key={v.id} className="relative pb-5 last:pb-0">
                  <span
                    aria-hidden
                    className={cn(
                      "absolute -left-[25.5px] top-1.5 size-2.5 rounded-full border-2 border-panel",
                      v.active
                        ? "bg-ok"
                        : v.status === "DRAFT"
                          ? "bg-signal"
                          : "bg-line-strong",
                    )}
                  />
                  <button
                    type="button"
                    onClick={() => setBenchId(v.id)}
                    aria-current={selected}
                    className={cn(
                      "w-full rounded-md border px-3 py-2.5 text-left",
                      selected
                        ? "border-cyan bg-cyan-wash/60"
                        : "border-transparent hover:border-line hover:bg-raised/50",
                    )}
                  >
                    <span className="flex items-center gap-2">
                      <span className="font-mono text-sm font-semibold text-ink">
                        {v.version}
                      </span>
                      <VersionBadge version={v} />
                    </span>
                    <time
                      dateTime={v.createdAt}
                      className="tabular mt-0.5 block text-xs text-ink-3"
                    >
                      {dateFormat.format(new Date(v.createdAt))}
                    </time>
                  </button>
                  {canManage && v.status === "DRAFT" && (
                    <div className="mt-2 flex items-center gap-2 px-3">
                      <Button
                        size="sm"
                        disabled={!rendered.has(v.id) || busy === v.id}
                        onClick={() =>
                          act(v.id, () =>
                            templatesApi.publish(template.id, v.id),
                          )
                        }
                      >
                        Publish
                      </Button>
                      {!rendered.has(v.id) && (
                        <span className="text-xs text-ink-3">
                          Test render it first
                        </span>
                      )}
                    </div>
                  )}
                  {canManage && v.status === "PUBLISHED" && (
                    <div className="mt-2 px-3">
                      <Button
                        size="sm"
                        variant="ghost"
                        disabled={busy === v.id}
                        onClick={() =>
                          act(v.id, () =>
                            templatesApi.deprecate(template.id, v.id),
                          )
                        }
                      >
                        Deprecate
                      </Button>
                    </div>
                  )}
                </li>
              );
            })}
          </ol>
        </section>

        <section aria-labelledby="bench-title" className="min-w-0">
          <div className="mb-3 flex items-baseline justify-between gap-3">
            <h2
              id="bench-title"
              className="font-condensed text-xl font-bold text-ink"
            >
              Test render
              {benchVersion && (
                <span className="ml-2 font-mono text-base font-medium text-ink-3">
                  {benchVersion.version}
                </span>
              )}
            </h2>
            {benchVersion && rendered.has(benchVersion.id) && (
              <Badge size="sm" variant="success">
                Rendered
              </Badge>
            )}
          </div>
          {benchVersion ? (
            <div className="rounded-lg border border-line bg-panel p-5">
              <TestBench
                key={benchVersion.id}
                versionId={benchVersion.id}
                workspaceId={canManage ? activeWorkspace?.id : undefined}
                onRendered={() =>
                  setRendered((all) =>
                    all.has(benchVersion.id)
                      ? all
                      : new Set(all).add(benchVersion.id),
                  )
                }
              />
            </div>
          ) : (
            <p className="text-sm text-ink-3">
              This template has no versions you can open.
            </p>
          )}
        </section>
      </div>
    </Page>
  );
}

function githubUrl(template: AppTemplateResponse): string {
  const base = `https://github.com/${template.sourceRepo}`;
  if (!template.sourceRef && !template.sourcePath) return base;
  return `${base}/tree/${encodeURIComponent(template.sourceRef ?? "HEAD")}/${template.sourcePath ?? ""}`;
}

function VersionBadge({ version }: { version: TemplateVersionResponse }) {
  if (version.active)
    return (
      <Badge size="sm" variant="success">
        Current
      </Badge>
    );
  if (version.status === "DRAFT")
    return (
      <Badge size="sm" variant="warning">
        Draft
      </Badge>
    );
  if (version.status === "DEPRECATED")
    return (
      <Badge size="sm" variant="secondary">
        Deprecated
      </Badge>
    );
  return (
    <Badge size="sm" variant="outline">
      Published
    </Badge>
  );
}

function Visibility({
  template,
  published,
  busy,
  onChange,
}: {
  template: AppTemplateResponse;
  published: boolean;
  busy: boolean;
  onChange: (visibility: "PRIVATE" | "PUBLIC") => void;
}) {
  const v = template.visibility;
  return (
    <section className="mb-10 flex flex-col gap-4 rounded-lg border border-line bg-panel p-5 sm:flex-row sm:items-center sm:justify-between">
      <div className="flex items-start gap-3">
        {v === "PUBLIC" ? (
          <Globe className="mt-0.5 size-5 text-cyan" />
        ) : (
          <Lock className="mt-0.5 size-5 text-ink-3" />
        )}
        <div>
          <p className="font-medium text-ink">
            {v === "PUBLIC"
              ? "Everyone can use this template"
              : v === "REVIEW"
                ? "Waiting for an admin to approve sharing"
                : "Only this workspace can use this template"}
          </p>
          <p className="text-sm text-ink-2">
            {v === "PRIVATE"
              ? published
                ? "Ask to share it and a platform admin reviews it for the catalog."
                : "Publish a version before asking to share it."
              : "Making it private removes it from the catalog right away."}
          </p>
        </div>
      </div>
      {v === "PRIVATE" ? (
        <Button
          variant="outline"
          disabled={busy || !published}
          onClick={() => onChange("PUBLIC")}
        >
          <Globe className="size-4" /> Ask to share
        </Button>
      ) : (
        <Button
          variant="outline"
          disabled={busy}
          onClick={() => onChange("PRIVATE")}
        >
          <Lock className="size-4" /> Make private
        </Button>
      )}
    </section>
  );
}
