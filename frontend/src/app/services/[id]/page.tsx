"use client";

import { UpgradePanel } from "@/components/services/UpgradePanel";
import { ActivityFeed } from "@/components/activity/ActivityFeed";
import { activityApi } from "@/lib/api/activity";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import {
  ArrowLeft,
  Check,
  Copy,
  ExternalLink,
  RefreshCw,
  RotateCcw,
  Trash2,
} from "lucide-react";
import { deploymentsApi } from "@/lib/api/deployments";
import { servicesApi } from "@/lib/api/services";
import { AppDeploymentResponse, AppServiceResponse } from "@/types/api";
import { Button, buttonClasses } from "@/components/ui/Button";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { ProvisionLine } from "@/components/services/ProvisionLine";
import { StatusMark } from "@/components/services/StatusMark";
import { isInProgress, templateKey } from "@/lib/applicationStatus";
import { LiveEvent, ProgressStage, useLiveEvents } from "@/lib/liveEvents";
import { ApiClientError } from "@/lib/api/client";
import { Badge } from "@/components/ui/Badge";
import { Dialog } from "@/components/ui/Dialog";
import { ErrorAlert } from "@/components/common/ErrorAlert";

function formatDeploymentStatus(status: string) {
  switch (status) {
    case "DEPLOYED":
      return { label: "Deployed", variant: "success" as const };
    case "PENDING":
    case "DEPLOYING":
      return { label: "In Progress", variant: "warning" as const };
    case "FAILED":
      return { label: "Failed", variant: "danger" as const };
    default:
      return { label: status, variant: "default" as const };
  }
}

export default function ServiceDetailPage() {
  const params = useParams<{ id: string }>();
  const router = useRouter();
  const [service, setService] = useState<AppServiceResponse | null>(null);
  const [deployments, setDeployments] = useState<AppDeploymentResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [deleting, setDeleting] = useState(false);
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = useState(false);
  const [deletePermanently, setDeletePermanently] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [retrying, setRetrying] = useState(false);
  const [retryError, setRetryError] = useState<string | null>(null);
  const [refreshing, setRefreshing] = useState(false);

  const serviceId = params?.id as string;

  const loadData = useCallback(
    async (quiet = false) => {
      if (!serviceId) return;
      if (!quiet) setRefreshing(true);
      try {
        const [serviceResponse, deploymentPage] = await Promise.all([
          servicesApi.getById(serviceId),
          deploymentsApi.getByService(serviceId, 0, 20),
        ]);
        setService(serviceResponse);
        setDeployments(deploymentPage.content || []);
      } catch (error) {
        if (error instanceof ApiClientError && error.status === 404) {
          setService((previous) => {
            if (previous?.status === "DELETING") router.replace("/services");
            return null;
          });
        } else if (!quiet) {
          console.error("Failed to load service details", error);
        }
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [serviceId, router],
  );

  useEffect(() => {
    queueMicrotask(() => loadData(true));
  }, [loadData]);

  const inProgress = !!service && isInProgress(service.status);
  const [stage, setStage] = useState<ProgressStage | null>(null);
  const onLiveEvent = useCallback(
    (event: LiveEvent) => {
      if (event.stage === "UPDATED") {
        void loadData(true);
      } else if (event.stage) {
        setStage(event.stage);
      }
    },
    [loadData],
  );
  const { connected } = useLiveEvents(
    inProgress ? `/services/${serviceId}/events` : null,
    onLiveEvent,
  );
  const polling = inProgress && !connected;
  useEffect(() => {
    if (!polling) return;
    const timer = window.setInterval(() => {
      if (document.visibilityState === "visible") loadData(true);
    }, 3000);
    return () => window.clearInterval(timer);
  }, [polling, loadData]);

  const handleRetry = async () => {
    if (!service) return;
    setRetrying(true);
    setRetryError(null);
    try {
      setService(await servicesApi.retry(service.id));
    } catch (err) {
      setRetryError(
        err instanceof Error ? err.message : "Could not retry provisioning",
      );
    } finally {
      setRetrying(false);
    }
  };

  const handleDeleteConfirm = async () => {
    if (!service) return;
    setDeleting(true);
    setDeleteError(null);
    try {
      await servicesApi.delete(service.id, deletePermanently);
      setIsDeleteDialogOpen(false);
      router.push("/services");
    } catch (err) {
      setDeleteError(
        err instanceof Error ? err.message : "Could not delete the service",
      );
    } finally {
      setDeleting(false);
    }
  };

  if (loading) {
    return (
      <Page>
        <div aria-busy aria-label="Loading service" className="space-y-6">
          <div className="h-12 w-72 rounded bg-raised motion-safe:animate-pulse" />
          <div className="h-64 rounded-lg bg-raised motion-safe:animate-pulse" />
        </div>
      </Page>
    );
  }

  if (!service) {
    return (
      <Page>
        <PageHeader
          title="Service not found"
          description="It may have been removed, or it belongs to a workspace you are not a member of."
          actions={
            <Link href="/services" className={buttonClasses("outline")}>
              <ArrowLeft className="size-4" /> All services
            </Link>
          }
        />
      </Page>
    );
  }

  const key = templateKey(service.templateVersion?.sourcePath);
  const canRetry = service.status === "FAILED" && !service.repositoryUrl;

  return (
    <Page>
      <PageHeader
        back={
          <Link
            href="/services"
            className="inline-flex items-center gap-1.5 text-sm text-ink-2 hover:text-ink"
          >
            <ArrowLeft className="size-4" /> Services
          </Link>
        }
        title={<span className="break-all">{service.name}</span>}
        description={service.description}
        actions={
          <>
            <Button
              variant="ghost"
              size="sm"
              onClick={() => loadData()}
              aria-label="Refresh"
              title="Refresh"
            >
              <RefreshCw
                className={refreshing ? "size-4 animate-spin" : "size-4"}
              />
            </Button>
            {canRetry && (
              <Button
                variant="secondary"
                isLoading={retrying}
                onClick={handleRetry}
              >
                {!retrying && <RotateCcw className="size-4" />}
                Try again
              </Button>
            )}
            <Button
              variant="danger"
              disabled={service.status === "DELETING"}
              onClick={() => {
                setDeleteError(null);
                setDeletePermanently(false);
                setIsDeleteDialogOpen(true);
              }}
            >
              <Trash2 className="size-4" />
              Remove
            </Button>
            {service.repositoryUrl && (
              <a
                href={service.repositoryUrl}
                target="_blank"
                rel="noreferrer"
                className={buttonClasses("primary")}
              >
                Open on GitHub
                <ExternalLink className="size-4" />
              </a>
            )}
          </>
        }
      />

      <section
        aria-label="Status"
        className="mb-8 rounded-lg border border-line bg-panel p-5 sm:p-6"
      >
        <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
          <StatusMark status={service.status} className="text-base" />
          {inProgress && (
            <span className="flex items-center gap-2 text-sm text-ink-3">
              <span
                aria-hidden
                className={
                  connected
                    ? "size-1.5 rounded-full bg-ok"
                    : "size-1.5 rounded-full bg-ink-3"
                }
              />
              {connected ? "Live" : "Checking every few seconds"}
            </span>
          )}
        </div>
        {service.status === "DELETING" ? (
          <p className="text-sm text-ink-2">
            The GitHub repository is being archived or deleted. The service
            disappears from the list when that finishes.
          </p>
        ) : (
          <ProvisionLine
            status={service.status}
            stage={inProgress ? stage : null}
          />
        )}
        {service.failureReason && (
          <div className="mt-5 rounded-md border-l-4 border-l-bad bg-bad-wash px-4 py-3 text-sm">
            <p className="font-semibold text-ink">What went wrong</p>
            <p className="mt-1 break-words font-mono text-[13px] text-ink-2">
              {service.failureReason}
            </p>
            {canRetry && (
              <p className="mt-2 text-ink-2">
                Try again runs the same template and options with a new job.
              </p>
            )}
          </div>
        )}
        {service.status === "PUSHED" &&
          (service.repositoryWarnings?.length ?? 0) > 0 && (
            <div className="mt-5 rounded-md border-l-4 border-l-warn bg-warn-wash px-4 py-3 text-sm">
              <p className="font-semibold text-ink">
                The code is on GitHub, but some repository settings were not
                applied
              </p>
              <ul className="mt-1 list-disc space-y-0.5 pl-5 text-ink-2">
                {service.repositoryWarnings!.map((w) => (
                  <li key={w}>{w}</li>
                ))}
              </ul>
              <p className="mt-2 text-ink-2">
                You can change these in the repository settings on GitHub.
              </p>
            </div>
          )}
        <ErrorAlert error={retryError} className="mt-4" />
      </section>

      {service.status === "PUSHED" && (
        <UpgradePanel
          serviceId={service.id}
          templateName={key ?? "The template"}
        />
      )}

      <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="min-w-0 space-y-10">
          <TitleBlock service={service} templateName={key} />
          <section aria-labelledby="service-activity">
            <h2
              id="service-activity"
              className="mb-4 font-condensed text-2xl font-bold text-ink"
            >
              Activity
            </h2>
            <ActivityFeed
              key={`${service.id}:${service.status}`}
              load={(_, cursor) => activityApi.service(service.id, cursor)}
              emptyText="No recorded activity for this service yet."
            />
          </section>
        </div>
        <aside className="space-y-3">
          <h2 className="font-condensed text-2xl font-bold text-ink">
            Deployments
          </h2>
          {deployments.length === 0 ? (
            <p className="text-sm leading-relaxed text-ink-2">
              Nothing deployed yet. Deployments will show here once the service
              has a target environment.
            </p>
          ) : (
            <ul className="divide-y divide-line rounded-lg border border-line bg-panel">
              {deployments.map((dep) => {
                const d = formatDeploymentStatus(dep.status);
                return (
                  <li
                    key={dep.id}
                    className="flex items-center justify-between gap-3 px-4 py-3 text-sm"
                  >
                    <span>
                      <span className="block font-medium text-ink">
                        {dep.environment}
                      </span>
                      <span className="font-mono text-xs text-ink-3">
                        {dep.version}
                      </span>
                    </span>
                    <Badge variant={d.variant} size="sm">
                      {d.label}
                    </Badge>
                  </li>
                );
              })}
            </ul>
          )}
        </aside>
      </div>

      <Dialog
        isOpen={isDeleteDialogOpen}
        onClose={() => setIsDeleteDialogOpen(false)}
        title={`Remove ${service.name}`}
      >
        <div className="space-y-4 text-sm leading-relaxed text-ink-2">
          <ErrorAlert error={deleteError} />
          {service.repositoryUrl || service.status === "CREATING" ? (
            <>
              <p>
                By default the GitHub repository for{" "}
                <strong className="font-mono text-ink">{service.name}</strong>{" "}
                is <strong>archived</strong>: it becomes read-only and can be
                unarchived on GitHub later.
              </p>
              <label className="flex items-start gap-3 rounded-md border border-bad/30 bg-bad-wash p-3 text-ink">
                <input
                  type="checkbox"
                  className="mt-1 size-4 accent-[var(--bad)]"
                  checked={deletePermanently}
                  onChange={(e) => setDeletePermanently(e.target.checked)}
                />
                <span>
                  Permanently delete the GitHub repository instead. Its code,
                  issues and history cannot be recovered.
                </span>
              </label>
            </>
          ) : (
            <p>
              <strong className="font-mono text-ink">{service.name}</strong> has
              no GitHub repository, so it is removed right away.
            </p>
          )}

          <div className="flex justify-end gap-2 pt-2">
            <Button
              type="button"
              variant="outline"
              autoFocus
              onClick={() => setIsDeleteDialogOpen(false)}
              disabled={deleting}
            >
              Cancel
            </Button>
            <Button
              type="button"
              variant="danger"
              isLoading={deleting}
              onClick={handleDeleteConfirm}
            >
              {deletePermanently ? "Delete permanently" : "Archive and remove"}
            </Button>
          </div>
        </div>
      </Dialog>
    </Page>
  );
}

function CopyLine({ text }: { text: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="flex items-center gap-2 rounded-[5px] border border-line bg-canvas py-1.5 pl-3 pr-1.5">
      <code className="min-w-0 flex-1 truncate font-mono text-[13px] text-ink">
        {text}
      </code>
      <button
        type="button"
        onClick={async () => {
          await navigator.clipboard.writeText(text);
          setCopied(true);
          window.setTimeout(() => setCopied(false), 1500);
        }}
        aria-label={copied ? "Copied" : "Copy clone command"}
        className="grid size-7 place-items-center rounded text-ink-3 hover:bg-raised hover:text-ink"
      >
        {copied ? (
          <Check className="size-4 text-ok" />
        ) : (
          <Copy className="size-4" />
        )}
      </button>
    </div>
  );
}

const longDate = new Intl.DateTimeFormat(undefined, {
  dateStyle: "medium",
  timeStyle: "short",
});

function TitleBlock({
  service,
  templateName,
}: {
  service: AppServiceResponse;
  templateName: string | null;
}) {
  const repo = service.repositoryUrl
    ?.replace(/^https?:\/\/(www\.)?github\.com\//, "")
    .replace(/\.git$/, "");
  const cells: { label: string; value: React.ReactNode; wide?: boolean }[] = [
    {
      label: "Template",
      value: (
        <span className="font-mono text-[13px]">
          {templateName ?? "Unknown"}
        </span>
      ),
    },
    { label: "Version", value: service.templateVersion?.version ?? "Unknown" },
    { label: "Owner", value: service.owner?.username ?? "Unknown" },
    {
      label: "Workspace",
      value: service.workspace ? (
        <Link
          href={`/workspaces/${service.workspace.id}`}
          className="text-cyan hover:underline"
        >
          {service.workspace.name}
        </Link>
      ) : (
        "Personal"
      ),
    },
    { label: "Created", value: longDate.format(new Date(service.createdAt)) },
    {
      label: "Last change",
      value: longDate.format(new Date(service.updatedAt)),
    },
  ];

  return (
    <section
      aria-label="Service sheet"
      className="sheet relative overflow-hidden rounded-lg border border-line"
    >
      <div className="space-y-6 p-6 sm:p-8">
        <div className="space-y-2">
          <p className="text-sm text-ink-3">Repository</p>
          {repo ? (
            <>
              <a
                href={service.repositoryUrl}
                target="_blank"
                rel="noreferrer"
                className="block break-all font-mono text-lg font-medium text-cyan hover:underline"
              >
                github.com/{repo}
              </a>
              <CopyLine
                text={`git clone ${service.repositoryUrl}${service.repositoryUrl?.endsWith(".git") ? "" : ".git"}`}
              />
            </>
          ) : (
            <p className="font-mono text-lg text-ink-3">
              {service.repositoryOwner
                ? `github.com/${service.repositoryOwner}/${service.name}`
                : "Not created yet"}
            </p>
          )}
        </div>
      </div>
      <dl className="grid grid-cols-2 border-t-2 border-ink/80 bg-panel/80 sm:grid-cols-3">
        {cells.map((c) => (
          <div
            key={c.label}
            className="border-b border-r border-line px-4 py-3 [&:nth-child(2n)]:border-r-0 sm:[&:nth-child(2n)]:border-r sm:[&:nth-child(3n)]:border-r-0"
          >
            <dt className="text-xs text-ink-3">{c.label}</dt>
            <dd className="mt-0.5 truncate text-sm font-medium text-ink">
              {c.value}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
