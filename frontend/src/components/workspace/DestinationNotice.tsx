"use client";

import Link from "next/link";
import { GitBranch, TriangleAlert } from "lucide-react";
import { WorkspaceResponse } from "@/types/api";
import { hasRole } from "@/lib/workspaceRoles";
import { demoRepositoryName } from "@/lib/demo";

interface DestinationNoticeProps {
  workspace: WorkspaceResponse | null;
  /** GitHub login of the workspace's active installation; null when none is connected. */
  githubLogin: string | null;
  loading: boolean;
  serviceName?: string;
  /** Set in the hosted demo: every repository goes to this organization instead. */
  demo?: { githubOrg: string; retentionHours: number } | null;
}

/** Tells the user exactly which GitHub account will own the repository before they create it. */
export function DestinationNotice({
  workspace,
  githubLogin,
  loading,
  serviceName,
  demo,
}: DestinationNoticeProps) {
  if (!workspace) return null;
  if (demo) {
    return (
      <p className="flex gap-3 rounded-md border-l-4 border-l-warn bg-warn-wash px-4 py-3 text-sm leading-relaxed text-ink">
        <GitBranch className="mt-0.5 size-4 shrink-0 text-warn" aria-hidden />
        <span>
          The repository will be created in the demo organization as{" "}
          <span className="font-mono font-semibold">
            github.com/{demo.githubOrg}/{demoRepositoryName(serviceName ?? "")}
          </span>
          . The suffix keeps names unique between visitors, and the repository
          is archived after {demo.retentionHours} hours.
        </span>
      </p>
    );
  }
  const settingsHref = `/workspaces/${workspace.id}`;

  if (loading) {
    return (
      <p className="rounded-md border border-line bg-panel px-4 py-3 text-sm text-ink-3">
        Checking the GitHub destination for {workspace.name}…
      </p>
    );
  }

  if (!hasRole(workspace, "ADMIN")) {
    return (
      <p
        role="status"
        className="flex gap-3 rounded-md border-l-4 border-l-warn bg-warn-wash px-4 py-3 text-sm leading-relaxed text-ink"
      >
        <TriangleAlert
          className="mt-0.5 size-4 shrink-0 text-warn"
          aria-hidden
        />
        <span>
          You are a member of <strong>{workspace.name}</strong>. Only owners and
          admins can create services here. Switch workspace to create one in
          your personal account.
        </span>
      </p>
    );
  }

  if (!githubLogin) {
    return (
      <p
        role="status"
        className="flex gap-3 rounded-md border-l-4 border-l-warn bg-warn-wash px-4 py-3 text-sm leading-relaxed text-ink"
      >
        <TriangleAlert
          className="mt-0.5 size-4 shrink-0 text-warn"
          aria-hidden
        />
        <span>
          <strong>{workspace.name}</strong> has no GitHub connection yet.{" "}
          <Link
            href={settingsHref}
            className="font-semibold text-signal-text underline underline-offset-2"
          >
            Connect GitHub
          </Link>{" "}
          before creating a service.
        </span>
      </p>
    );
  }

  return (
    <p className="flex gap-3 rounded-md border-l-4 border-l-cyan bg-cyan-wash px-4 py-3 text-sm leading-relaxed text-ink">
      <GitBranch className="mt-0.5 size-4 shrink-0 text-cyan" aria-hidden />
      <span>
        The repository will be created in{" "}
        <span className="font-mono font-semibold text-cyan">
          github.com/{githubLogin}/{serviceName || "<service-name>"}
        </span>{" "}
        (
        {workspace.type === "PERSONAL"
          ? "your personal account"
          : "organization"}{" "}
        workspace <strong>{workspace.name}</strong>).{" "}
        <Link
          href={settingsHref}
          className="text-cyan underline underline-offset-2"
        >
          Change
        </Link>
      </span>
    </p>
  );
}
