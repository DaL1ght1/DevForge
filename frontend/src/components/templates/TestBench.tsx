"use client";

import { useEffect, useMemo, useState } from "react";
import { Loader2 } from "lucide-react";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { ServicePreview } from "@/components/services/ServicePreview";
import { templatesApi } from "@/lib/api/templates";
import {
  FeatureSelection,
  blockedReason,
  initialVariables,
  selectionErrors,
  toggleFeature,
} from "@/lib/templateSelection";
import { cn } from "@/lib/utils";
import type {
  AppServiceCreationDto,
  ServicePreviewResponse,
  TemplateOptionsResponse,
} from "@/types/api";

function requiredDefaults(options: TemplateOptionsResponse): FeatureSelection {
  const features: FeatureSelection = {};
  for (const group of options.features) {
    if (group.required && group.options.length > 0) {
      features[group.id] = [group.options[0].id];
    }
  }
  return features;
}

/** Renders one version with any option mix, the same way a new service would be. */
export function TestBench({
  versionId,
  workspaceId,
  onRendered,
}: {
  versionId: string;
  workspaceId?: string;
  onRendered: (preview: ServicePreviewResponse) => void;
}) {
  const [loaded, setLoaded] = useState<{
    versionId: string;
    options: TemplateOptionsResponse | null;
    error: Error | null;
  } | null>(null);
  const [features, setFeatures] = useState<FeatureSelection>({});

  useEffect(() => {
    let cancelled = false;
    templatesApi
      .options(versionId)
      .then((options) => {
        if (cancelled) return;
        setFeatures(requiredDefaults(options));
        setLoaded({ versionId, options, error: null });
      })
      .catch((err) => {
        if (!cancelled)
          setLoaded({
            versionId,
            options: null,
            error: err instanceof Error ? err : new Error(String(err)),
          });
      });
    return () => {
      cancelled = true;
    };
  }, [versionId]);

  const current = loaded?.versionId === versionId ? loaded : null;
  const options = current?.options ?? null;
  const variables = useMemo(
    () => (options ? initialVariables(options) : {}),
    [options],
  );
  const problems = options ? selectionErrors(options, variables, features) : [];

  const request = useMemo<AppServiceCreationDto | null>(
    () =>
      options && problems.length === 0
        ? {
            name: "test-render",
            templateVersionId: versionId,
            variables,
            features,
            workspaceId,
          }
        : null,
    [options, versionId, variables, features, workspaceId, problems.length],
  );

  if (!current) {
    return (
      <p className="flex items-center gap-2 text-sm text-ink-3">
        <Loader2 className="size-4 animate-spin" /> Reading the manifest
      </p>
    );
  }
  if (!options) return <ErrorAlert error={current.error} />;

  return (
    <div className="space-y-5">
      {options.features.length > 0 && (
        <div className="space-y-3">
          {options.features.map((group) => (
            <fieldset
              key={group.id}
              className="flex flex-wrap items-center gap-1.5"
            >
              <legend className="mb-1.5 w-full text-xs font-medium text-ink-3">
                {group.label}
                {group.kind === "CHOICE" ? "" : " (any)"}
              </legend>
              {group.options.map((option) => {
                const selected = (features[group.id] ?? []).includes(option.id);
                const blocked = selected
                  ? null
                  : blockedReason(options, features, option);
                return (
                  <button
                    key={option.id}
                    type="button"
                    aria-pressed={selected}
                    disabled={!!blocked}
                    title={blocked ?? option.description ?? undefined}
                    onClick={() =>
                      setFeatures((f) => toggleFeature(f, group, option.id))
                    }
                    className={cn(
                      "h-7 rounded-full border px-3 text-xs font-medium",
                      selected
                        ? "border-cyan bg-cyan-wash text-cyan"
                        : "border-line text-ink-2 hover:border-line-strong hover:text-ink",
                      blocked && "cursor-not-allowed opacity-45",
                    )}
                  >
                    {option.label}
                  </button>
                );
              })}
            </fieldset>
          ))}
        </div>
      )}
      {problems.length > 0 && (
        <ul className="space-y-0.5 text-sm text-warn">
          {problems.map((p) => (
            <li key={p}>{p}</li>
          ))}
        </ul>
      )}
      <ServicePreview
        kind="service"
        request={request}
        onRendered={onRendered}
      />
    </div>
  );
}
