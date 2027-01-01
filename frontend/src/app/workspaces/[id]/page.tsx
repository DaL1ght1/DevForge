"use client";

import { ActivityFeed } from "@/components/activity/ActivityFeed";
import { SlackCard } from "@/components/workspace/SlackCard";
import { activityApi } from "@/lib/api/activity";
import { hasRole } from "@/lib/workspaceRoles";
import Link from "next/link";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import {
  useParams,
  usePathname,
  useRouter,
  useSearchParams,
} from "next/navigation";
import { Suspense, useEffect, useState } from "react";
import { ArrowLeft } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { Button, buttonClasses } from "@/components/ui/Button";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { GithubConnectionCard } from "@/components/workspace/GithubConnectionCard";
import { MembersCard } from "@/components/workspace/MembersCard";
import { useWorkspace } from "@/context/WorkspaceContext";
import { workspacesApi } from "@/lib/api/workspaces";
import { githubCallbackMessage } from "@/lib/githubCallback";
import { WorkspaceResponse } from "@/types/api";

function WorkspaceDetail() {
  const params = useParams<{ id: string }>();
  const workspaceId = params?.id as string;
  const router = useRouter();
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const { setActiveWorkspaceId, refreshWorkspaces } = useWorkspace();
  const [workspace, setWorkspace] = useState<WorkspaceResponse | null>(null);
  const [error, setError] = useState<Error | null>(null);
  // Read the GitHub redirect result once, then drop it from the URL so reloads don't repeat it.
  const [callback] = useState(() =>
    githubCallbackMessage(
      searchParams.get("github"),
      searchParams.get("reason"),
    ),
  );

  useEffect(() => {
    if (searchParams.has("github")) router.replace(pathname);
  }, [searchParams, router, pathname]);

  useEffect(() => {
    if (!workspaceId) return;
    let cancelled = false;
    workspacesApi
      .getById(workspaceId)
      .then((ws) => {
        if (cancelled) return;
        setWorkspace(ws);
        setActiveWorkspaceId(ws.id);
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(
            err instanceof Error ? err : new Error("Workspace not found"),
          );
        }
      });
    return () => {
      cancelled = true;
    };
  }, [workspaceId, setActiveWorkspaceId]);

  const handleLeft = async () => {
    const remaining = await refreshWorkspaces();
    const personal = remaining.find((w) => w.type === "PERSONAL");
    if (personal) setActiveWorkspaceId(personal.id);
    router.push("/workspaces");
  };

  if (error) {
    return (
      <Page className="max-w-3xl">
        <div className="space-y-4">
          <ErrorAlert error={error} />
          <Link href="/workspaces">
            <Button variant="outline" size="sm">
              <ArrowLeft className="h-3.5 w-3.5" /> All workspaces
            </Button>
          </Link>
        </div>
      </Page>
    );
  }

  if (!workspace) {
    return (
      <Page className="max-w-3xl">
        <p role="status" className="text-sm text-ink-3">
          Loading workspace
        </p>
      </Page>
    );
  }

  return (
    <Page className="max-w-3xl">
      <div className="space-y-6">
        <PageHeader
          className="mb-2"
          back={
            <Link
              href="/workspaces"
              className="inline-flex items-center gap-1.5 text-sm text-ink-2 hover:text-ink"
            >
              <ArrowLeft className="size-4" /> Workspaces
            </Link>
          }
          title={workspace.name}
          description={
            <span className="flex flex-wrap items-center gap-2">
              {workspace.type === "PERSONAL"
                ? "Personal workspace"
                : "Organization workspace"}
              <Badge variant="info" size="sm">
                You are {workspace.role.toLowerCase()}
              </Badge>
            </span>
          }
          actions={
            <Link href="/services" className={buttonClasses("outline")}>
              View services
            </Link>
          }
        />

        <GithubConnectionCard
          workspace={workspace}
          callbackMessage={callback}
        />
        <MembersCard workspace={workspace} onLeft={() => void handleLeft()} />
        {hasRole(workspace, "ADMIN") && (
          <SlackCard workspaceId={workspace.id} />
        )}
        <section aria-labelledby="activity-title" className="pt-4">
          <h2
            id="activity-title"
            className="mb-4 font-condensed text-2xl font-bold text-ink"
          >
            Activity
          </h2>
          <ActivityFeed
            key={workspace.id}
            load={(filter, cursor) =>
              activityApi.workspace(workspace.id, filter, cursor)
            }
            controls={
              hasRole(workspace, "ADMIN")
                ? {
                    exportUrl: (filter) =>
                      activityApi.exportUrl(workspace.id, filter),
                  }
                : undefined
            }
            emptyText="Nothing has happened here yet. Creating services, inviting people and connecting GitHub all show up in this feed."
          />
        </section>
      </div>
    </Page>
  );
}

export default function WorkspacePage() {
  return (
    <Suspense fallback={null}>
      <WorkspaceDetail />
    </Suspense>
  );
}
