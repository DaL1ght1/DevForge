"use client";

import Link from "next/link";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { Building2, ChevronRight, Plus, UserRound } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Input } from "@/components/ui/Input";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { useWorkspace } from "@/context/WorkspaceContext";
import { workspacesApi } from "@/lib/api/workspaces";
import { githubCallbackMessage } from "@/lib/githubCallback";

function WorkspacesContent() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const {
    workspaces,
    activeWorkspace,
    isLoading,
    refreshWorkspaces,
    setActiveWorkspaceId,
  } = useWorkspace();
  const [name, setName] = useState("");
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  // GitHub redirects here only when the request could not be tied to a workspace.
  const [callback] = useState(() =>
    githubCallbackMessage(
      searchParams.get("github"),
      searchParams.get("reason"),
    ),
  );

  const handleCreate = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setCreating(true);
    setError(null);
    try {
      const created = await workspacesApi.createOrganization(name.trim());
      await refreshWorkspaces();
      setActiveWorkspaceId(created.id);
      router.push(`/workspaces/${created.id}`);
    } catch (err) {
      setError(
        err instanceof Error ? err : new Error("Could not create organization"),
      );
      setCreating(false);
    }
  };

  return (
    <Page className="max-w-3xl">
      <div className="space-y-6">
        <PageHeader
          className="mb-2"
          title="Workspaces"
          description="Your personal workspace creates repositories in your own GitHub account. Organization workspaces create them in a connected GitHub organization."
        />

        {callback && (
          <p
            role="status"
            className="rounded-md border-l-4 border-l-warn bg-warn-wash px-4 py-3 text-sm text-ink"
          >
            {callback.text}
          </p>
        )}

        <Card className="border-line bg-panel">
          <CardContent className="p-0">
            {isLoading ? (
              <p className="p-5 text-sm text-ink-3">Loading workspaces…</p>
            ) : (
              <ul className="divide-y divide-line">
                {workspaces.map((workspace) => (
                  <li key={workspace.id}>
                    <Link
                      href={`/workspaces/${workspace.id}`}
                      onClick={() => setActiveWorkspaceId(workspace.id)}
                      aria-current={
                        workspace.id === activeWorkspace?.id
                          ? "true"
                          : undefined
                      }
                      className="flex items-center justify-between gap-3 p-4 hover:bg-panel focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-cyan"
                    >
                      <span className="flex items-center gap-3 min-w-0">
                        {workspace.type === "PERSONAL" ? (
                          <UserRound className="h-4 w-4 text-ink-3 shrink-0" />
                        ) : (
                          <Building2 className="h-4 w-4 text-ink-3 shrink-0" />
                        )}
                        <span className="min-w-0">
                          <span className="block text-sm font-medium text-ink truncate">
                            {workspace.name}
                          </span>
                          <span className="block text-xs text-ink-3">
                            {workspace.type === "PERSONAL"
                              ? "Personal workspace"
                              : "Organization workspace"}
                          </span>
                        </span>
                      </span>
                      <span className="flex items-center gap-2 shrink-0">
                        {workspace.id === activeWorkspace?.id && (
                          <Badge variant="info" size="sm">
                            Current
                          </Badge>
                        )}
                        <Badge variant="outline" size="sm">
                          {workspace.role.charAt(0) +
                            workspace.role.slice(1).toLowerCase()}
                        </Badge>
                        <ChevronRight className="h-4 w-4 text-ink-3" />
                      </span>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>

        <Card className="border-line bg-panel">
          <CardHeader className="pb-3 border-b border-line">
            <CardTitle className="text-sm text-ink flex items-center gap-2">
              <Building2 className="h-4 w-4 text-cyan" />
              Create an organization workspace
            </CardTitle>
            <CardDescription>
              You become its owner. Connect a GitHub organization afterwards.
            </CardDescription>
          </CardHeader>
          <CardContent className="p-5">
            <form onSubmit={handleCreate} className="space-y-4">
              <ErrorAlert error={error} />
              <Input
                id="organization-name"
                name="name"
                label="Organization name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                minLength={2}
                maxLength={100}
                autoComplete="organization"
                required
              />
              <Button
                type="submit"
                variant="primary"
                size="sm"
                isLoading={creating}
              >
                <Plus className="h-3.5 w-3.5" />
                Create organization
              </Button>
            </form>
          </CardContent>
        </Card>
      </div>
    </Page>
  );
}

export default function WorkspacesPage() {
  return (
    <Suspense fallback={null}>
      <WorkspacesContent />
    </Suspense>
  );
}
