"use client";

import { FormEvent, useEffect, useState } from "react";
import { Check, Copy, KeySquare, Plus, Trash2 } from "lucide-react";
import { tokensApi } from "@/lib/api/tokens";
import { workspacesApi } from "@/lib/api/workspaces";
import {
  EXPIRY_OPTIONS,
  SCOPES,
  tokenFormErrors,
  tokenState,
  toggleScope,
} from "@/lib/apiTokens";
import { relativeTime } from "@/lib/notifications";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Dialog } from "@/components/ui/Dialog";
import { Input } from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import type {
  ApiTokenResponse,
  CreatedApiTokenResponse,
  TokenScope,
  WorkspaceResponse,
} from "@/types/api";

function asError(err: unknown): Error {
  return err instanceof Error ? err : new Error(String(err));
}

const STATE_BADGE = {
  active: { variant: "success", label: "Active" },
  expired: { variant: "warning", label: "Expired" },
  revoked: { variant: "default", label: "Revoked" },
} as const;

export function TokensCard() {
  const [tokens, setTokens] = useState<ApiTokenResponse[] | null>(null);
  const [workspaces, setWorkspaces] = useState<WorkspaceResponse[]>([]);
  const [error, setError] = useState<Error | null>(null);
  const [creating, setCreating] = useState(false);
  const [created, setCreated] = useState<CreatedApiTokenResponse | null>(null);
  const [revoking, setRevoking] = useState<ApiTokenResponse | null>(null);

  useEffect(() => {
    let cancelled = false;
    Promise.all([tokensApi.list(), workspacesApi.list()])
      .then(([t, w]) => {
        if (cancelled) return;
        setTokens(t);
        setWorkspaces(w);
      })
      .catch((err) => {
        if (!cancelled) setError(asError(err));
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const onCreated = (result: CreatedApiTokenResponse) => {
    setTokens((prev) => [result.token, ...(prev ?? [])]);
    setCreating(false);
    setCreated(result);
  };

  const revoke = async (token: ApiTokenResponse) => {
    setError(null);
    try {
      await tokensApi.revoke(token.id);
      setTokens((prev) =>
        (prev ?? []).map((t) =>
          t.id === token.id ? { ...t, revokedAt: new Date().toISOString() } : t,
        ),
      );
      setRevoking(null);
    } catch (err) {
      setError(asError(err));
    }
  };

  return (
    <Card className="border-line bg-panel">
      <CardHeader className="flex-row items-start justify-between gap-4">
        <div>
          <CardTitle className="flex items-center gap-2 text-base">
            <KeySquare className="size-4 text-cyan" /> Access tokens
          </CardTitle>
          <CardDescription>
            For scripts, CI jobs and the DevForge CLI. Each token works in one
            workspace and only does what you allow.
          </CardDescription>
        </div>
        <Button
          variant="outline"
          size="sm"
          onClick={() => setCreating(true)}
          disabled={!tokens}
        >
          <Plus className="size-4" /> New token
        </Button>
      </CardHeader>
      <CardContent className="space-y-4">
        <ErrorAlert error={error} />
        {created && (
          <SecretReveal created={created} onDone={() => setCreated(null)} />
        )}
        {tokens === null ? (
          !error && <p className="text-sm text-ink-3">Loading</p>
        ) : tokens.length === 0 ? (
          <p className="rounded-md border border-dashed border-line px-4 py-6 text-center text-sm text-ink-2">
            No tokens yet. Create one to call the API from a script or CI job.
          </p>
        ) : (
          <ul className="divide-y divide-line rounded-md border border-line">
            {tokens.map((t) => {
              const state = tokenState(t);
              return (
                <li
                  key={t.id}
                  className="flex flex-wrap items-center gap-x-4 gap-y-1 px-4 py-3"
                >
                  <div className="min-w-0 flex-1">
                    <p className="flex items-center gap-2 text-sm font-medium text-ink">
                      <span className="truncate">{t.name}</span>
                      <Badge variant={STATE_BADGE[state].variant} size="sm">
                        {STATE_BADGE[state].label}
                      </Badge>
                    </p>
                    <p className="text-xs text-ink-3">
                      <code className="font-mono">{t.prefix}…</code> in{" "}
                      {t.workspaceName}, {t.scopes.join(", ")}
                    </p>
                    <p className="text-xs text-ink-3">
                      {t.lastUsedAt
                        ? `Used ${relativeTime(t.lastUsedAt)}`
                        : "Never used"}
                      {t.expiresAt && state === "active"
                        ? `, expires ${new Date(t.expiresAt).toLocaleDateString()}`
                        : ""}
                    </p>
                  </div>
                  {state === "active" && (
                    <Button
                      variant="ghost"
                      size="sm"
                      onClick={() => setRevoking(t)}
                      aria-label={`Revoke ${t.name}`}
                    >
                      <Trash2 className="size-4" /> Revoke
                    </Button>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </CardContent>

      <Dialog
        isOpen={creating}
        onClose={() => setCreating(false)}
        title="New access token"
        description="You will see the token once, right after you create it."
      >
        <CreateTokenForm
          workspaces={workspaces}
          onCreated={onCreated}
          onCancel={() => setCreating(false)}
        />
      </Dialog>

      <Dialog
        isOpen={revoking !== null}
        onClose={() => setRevoking(null)}
        title="Revoke token"
        description={
          revoking
            ? `Anything using “${revoking.name}” stops working right away. You cannot undo this.`
            : undefined
        }
      >
        <div className="flex justify-end gap-2">
          <Button variant="outline" onClick={() => setRevoking(null)}>
            Keep it
          </Button>
          <Button
            variant="danger"
            onClick={() => revoking && void revoke(revoking)}
          >
            Revoke token
          </Button>
        </div>
      </Dialog>
    </Card>
  );
}

function SecretReveal({
  created,
  onDone,
}: {
  created: CreatedApiTokenResponse;
  onDone: () => void;
}) {
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(created.secret);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  };

  return (
    <div
      role="status"
      className="space-y-3 rounded-md border border-ok/40 bg-ok-wash p-4"
    >
      <p className="text-sm font-medium text-ink">
        “{created.token.name}” is ready. Copy it now: it will not be shown
        again.
      </p>
      <div className="flex items-stretch gap-2">
        <code className="min-w-0 flex-1 overflow-x-auto whitespace-nowrap rounded-[5px] border border-line bg-panel px-3 py-2 font-mono text-sm text-ink">
          {created.secret}
        </code>
        <Button
          variant="outline"
          onClick={() => void copy()}
          aria-label="Copy token"
        >
          {copied ? (
            <Check className="size-4 text-ok" />
          ) : (
            <Copy className="size-4" />
          )}
          {copied ? "Copied" : "Copy"}
        </Button>
      </div>
      <p className="text-xs text-ink-2">
        Send it as{" "}
        <code className="font-mono">Authorization: Bearer {"<token>"}</code> to
        the API.
      </p>
      <Button variant="ghost" size="sm" onClick={onDone}>
        I have saved it
      </Button>
    </div>
  );
}

function CreateTokenForm({
  workspaces,
  onCreated,
  onCancel,
}: {
  workspaces: WorkspaceResponse[];
  onCreated: (result: CreatedApiTokenResponse) => void;
  onCancel: () => void;
}) {
  const [name, setName] = useState("");
  const [workspaceId, setWorkspaceId] = useState(workspaces[0]?.id ?? "");
  const [scopes, setScopes] = useState<TokenScope[]>(["services:read"]);
  const [expiry, setExpiry] = useState("90");
  const [touched, setTouched] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<Error | null>(null);

  const errors = tokenFormErrors({ name, workspaceId, scopes });
  const shown = touched ? errors : {};

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setTouched(true);
    if (Object.keys(errors).length > 0) return;
    setSaving(true);
    setError(null);
    try {
      onCreated(
        await tokensApi.create({
          name: name.trim(),
          workspaceId,
          scopes,
          expiresInDays: expiry === "never" ? null : Number(expiry),
        }),
      );
    } catch (err) {
      setError(asError(err));
    } finally {
      setSaving(false);
    }
  };

  return (
    <form onSubmit={submit} className="space-y-4" noValidate>
      <Input
        id="token-name"
        label="Name"
        placeholder="GitHub Actions deploy"
        maxLength={80}
        value={name}
        onChange={(e) => setName(e.target.value)}
        error={shown.name}
      />
      <Select
        id="token-workspace"
        label="Workspace"
        value={workspaceId}
        onChange={(e) => setWorkspaceId(e.target.value)}
        error={shown.workspaceId}
        options={workspaces.map((w) => ({ value: w.id, label: w.name }))}
      />
      <fieldset className="space-y-2">
        <legend className="mb-1 text-sm font-medium text-ink">
          Permissions
        </legend>
        {SCOPES.map((s) => (
          <label key={s.scope} className="flex items-start gap-2.5 text-sm">
            <input
              type="checkbox"
              className="mt-0.5 size-4 accent-[var(--color-cyan)]"
              checked={scopes.includes(s.scope)}
              onChange={(e) =>
                setScopes((prev) =>
                  toggleScope(prev, s.scope, e.target.checked),
                )
              }
            />
            <span>
              <span className="block text-ink">{s.label}</span>
              <span className="block text-xs text-ink-3">{s.hint}</span>
            </span>
          </label>
        ))}
        {shown.scopes && (
          <p role="alert" className="text-xs text-bad">
            {shown.scopes}
          </p>
        )}
      </fieldset>
      <Select
        id="token-expiry"
        label="Expires after"
        value={expiry}
        onChange={(e) => setExpiry(e.target.value)}
        options={EXPIRY_OPTIONS.map((o) => ({
          value: o.days === null ? "never" : String(o.days),
          label: o.label,
        }))}
      />
      <ErrorAlert error={error} />
      <div className="flex justify-end gap-2">
        <Button type="button" variant="outline" onClick={onCancel}>
          Cancel
        </Button>
        <Button type="submit" isLoading={saving}>
          Create token
        </Button>
      </div>
    </form>
  );
}
