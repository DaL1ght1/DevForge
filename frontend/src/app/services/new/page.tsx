"use client";

import { RepositoryOptionsForm } from "@/components/services/RepositoryOptionsForm";
import {
  defaultRepositoryOptions,
  hasChoices,
  repositoryOptionErrors,
  toRequest,
} from "@/lib/repositoryOptions";
import Link from "next/link";
import { useRouter } from "next/navigation";
import React, { useEffect, useMemo, useState } from "react";
import { ArrowLeft, Loader2 } from "lucide-react";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { EmptyState } from "@/components/common/EmptyState";
import { Page, PageHeader } from "@/components/layout/PageHeader";
import { StackMark } from "@/components/services/StackMark";
import { ServicePreview } from "@/components/services/ServicePreview";
import { TemplateOptionsForm } from "@/components/services/TemplateOptionsForm";
import { Button, buttonClasses } from "@/components/ui/Button";
import { Input } from "@/components/ui/Input";
import { Textarea } from "@/components/ui/Textarea";
import { DestinationNotice } from "@/components/workspace/DestinationNotice";
import { DEMO_QUOTA_CHANGED } from "@/lib/api/demo";
import { demoRepositoryName } from "@/lib/demo";
import { useDemo } from "@/lib/useDemo";
import { useWorkspace } from "@/context/WorkspaceContext";
import { ApiClientError } from "@/lib/api/client";
import { GITHUB_NOT_CONNECTED, githubApi } from "@/lib/api/github";
import { servicesApi } from "@/lib/api/services";
import { templatesApi } from "@/lib/api/templates";
import { formatIdentifier } from "@/lib/identifiers";
import {
  FeatureSelection,
  initialVariables,
  selectedLabels,
  selectionErrors,
} from "@/lib/templateSelection";
import { hasRole } from "@/lib/workspaceRoles";
import { cn } from "@/lib/utils";
import { AppTemplateResponse, TemplateOptionsResponse } from "@/types/api";

const NAME_PATTERN = /^[a-z0-9-]{3,20}$/;

function unique(values: (string | undefined)[]) {
  return Array.from(new Set(values.filter((v): v is string => !!v)));
}

function versionId(t: AppTemplateResponse) {
  return t.templateVersionId || t.id;
}

export default function NewServicePage() {
  const router = useRouter();
  const { activeWorkspace } = useWorkspace();
  const [templates, setTemplates] = useState<AppTemplateResponse[]>([]);
  const [loadingTemplates, setLoadingTemplates] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [language, setLanguage] = useState("");
  const [framework, setFramework] = useState("");
  const [buildTool, setBuildTool] = useState("");
  const [name, setName] = useState("");
  const [nameTouched, setNameTouched] = useState(false);
  const [description, setDescription] = useState("");
  const [loadedOptions, setLoadedOptions] = useState<{
    templateId: string;
    options: TemplateOptionsResponse | null;
    error: string | null;
  } | null>(null);
  const [variables, setVariables] = useState<Record<string, string>>({});
  const [features, setFeatures] = useState<FeatureSelection>({});
  const [repository, setRepository] = useState(defaultRepositoryOptions);
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<Error | null>(null);
  const [githubMissing, setGithubMissing] = useState(false);
  const [destination, setDestination] = useState<{
    workspaceId: string;
    login: string | null;
  } | null>(null);

  useEffect(() => {
    if (!activeWorkspace) return;
    let cancelled = false;
    githubApi
      .listLinked(activeWorkspace.id)
      .then((installations) => {
        if (cancelled) return;
        const active = installations.find((i) => i.status === "ACTIVE");
        setDestination({
          workspaceId: activeWorkspace.id,
          login: active?.accountLogin ?? null,
        });
      })
      .catch(() => {
        if (!cancelled)
          setDestination({ workspaceId: activeWorkspace.id, login: null });
      });
    return () => {
      cancelled = true;
    };
  }, [activeWorkspace]);

  const demo = useDemo();
  const demoDestination =
    demo?.enabled && demo.githubOrg
      ? { githubOrg: demo.githubOrg, retentionHours: demo.retentionHours ?? 24 }
      : null;
  const destinationLoading =
    demo === null ||
    (!demoDestination &&
      !!activeWorkspace &&
      destination?.workspaceId !== activeWorkspace.id);
  const destinationLogin = demoDestination
    ? demoDestination.githubOrg
    : destinationLoading
      ? null
      : (destination?.login ?? null);

  useEffect(() => {
    let cancelled = false;
    templatesApi
      .list(0, 100, activeWorkspace?.id)
      .then((page) => {
        if (cancelled) return;
        const list = page.content || [];
        setTemplates(list);
        setLoadError(null);
        const first = list[0];
        if (first) {
          setLanguage(first.language || "");
          setFramework(first.framework || "");
          setBuildTool(first.buildTool || "");
        }
      })
      .catch((err: unknown) => {
        if (!cancelled)
          setLoadError(
            err instanceof Error ? err.message : "Could not load templates",
          );
      })
      .finally(() => {
        if (!cancelled) setLoadingTemplates(false);
      });
    return () => {
      cancelled = true;
    };
  }, [reloadKey, activeWorkspace?.id]);

  const languages = useMemo(
    () => unique(templates.map((t) => t.language)),
    [templates],
  );
  const frameworks = useMemo(
    () =>
      unique(
        templates
          .filter((t) => t.language === language)
          .map((t) => t.framework),
      ),
    [templates, language],
  );
  const buildTools = useMemo(
    () =>
      unique(
        templates
          .filter((t) => t.language === language && t.framework === framework)
          .map((t) => t.buildTool),
      ),
    [templates, language, framework],
  );

  const template = useMemo(
    () =>
      templates.find(
        (t) =>
          t.language === language &&
          t.framework === framework &&
          t.buildTool === buildTool,
      ) ?? null,
    [templates, language, framework, buildTool],
  );
  const templateId = template ? versionId(template) : null;

  const chooseLanguage = (value: string) => {
    setLanguage(value);
    const first = templates.find((t) => t.language === value);
    setFramework(first?.framework || "");
    setBuildTool(first?.buildTool || "");
  };

  const chooseFramework = (value: string) => {
    setFramework(value);
    const first = templates.find(
      (t) => t.language === language && t.framework === value,
    );
    setBuildTool(first?.buildTool || "");
  };

  useEffect(() => {
    if (!templateId) return;
    let cancelled = false;
    templatesApi
      .options(templateId)
      .then((opts) => {
        if (cancelled) return;
        setLoadedOptions({ templateId, options: opts, error: null });
        setVariables(initialVariables(opts));
        setFeatures({});
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        setLoadedOptions({
          templateId,
          options: null,
          error:
            err instanceof Error
              ? err.message
              : "Could not load the template's options",
        });
      });
    return () => {
      cancelled = true;
    };
  }, [templateId]);

  const current =
    loadedOptions?.templateId === templateId ? loadedOptions : null;
  const options = current?.options ?? null;
  const optionsError = current?.error ?? null;

  const optionErrors = useMemo(
    () => (options ? selectionErrors(options, variables, features) : []),
    [options, variables, features],
  );
  const chosen = options ? selectedLabels(options, features) : [];
  const nameValid = NAME_PATTERN.test(name);
  const ready =
    !!templateId && !!options && optionErrors.length === 0 && nameValid;
  const destinationReady =
    !!activeWorkspace &&
    hasRole(activeWorkspace, "ADMIN") &&
    !destinationLoading &&
    !!destinationLogin;

  const previewRequest = useMemo(
    () =>
      ready && templateId
        ? {
            name,
            description: description || undefined,
            templateVersionId: templateId,
            variables,
            features,
          }
        : null,
    [ready, templateId, name, description, variables, features],
  );

  const repositoryErrors = repositoryOptionErrors(repository);

  const create = async (e: React.FormEvent) => {
    e.preventDefault();
    setNameTouched(true);
    if (!ready || !templateId || repositoryErrors.length > 0) return;
    setCreateError(null);
    setGithubMissing(false);
    setCreating(true);
    try {
      const created = await servicesApi.create({
        name,
        description: description || undefined,
        templateVersionId: templateId,
        variables,
        features,
        workspaceId: activeWorkspace?.id,
        repository: hasChoices(repository) ? toRequest(repository) : undefined,
      });
      if (demoDestination) window.dispatchEvent(new Event(DEMO_QUOTA_CHANGED));
      router.push(created?.id ? `/services/${created.id}` : "/services");
    } catch (err) {
      setCreateError(
        err instanceof Error ? err : new Error("Could not create the service"),
      );
      setGithubMissing(
        err instanceof ApiClientError && err.error === GITHUB_NOT_CONNECTED,
      );
      setCreating(false);
    }
  };

  if (loadingTemplates) {
    return (
      <Page wide>
        <div
          role="status"
          className="flex items-center gap-2 text-sm text-ink-2"
        >
          <Loader2 className="size-4 animate-spin" /> Loading templates
        </div>
      </Page>
    );
  }

  if (templates.length === 0) {
    return (
      <Page>
        <PageHeader title="New service" />
        <EmptyState
          title="No templates yet"
          description="An admin needs to sync the templates folder before services can be created. Admins can use Sync templates in the sidebar."
          action={
            <div className="flex gap-2">
              <Button
                variant="outline"
                onClick={() => {
                  setLoadingTemplates(true);
                  setReloadKey((k) => k + 1);
                }}
              >
                Check again
              </Button>
            </div>
          }
        />
        <ErrorAlert error={loadError} className="mt-4" />
      </Page>
    );
  }

  return (
    <Page wide>
      <PageHeader
        back={
          <Link
            href="/services"
            className="inline-flex items-center gap-1.5 text-sm text-ink-2 hover:text-ink"
          >
            <ArrowLeft className="size-4" /> Services
          </Link>
        }
        title="New service"
        description="Pick a stack, name the service and choose its options. The preview shows the exact files that will be pushed."
      />

      <div className="grid items-start gap-10 xl:grid-cols-[minmax(0,0.9fr)_minmax(0,1.1fr)]">
        <form onSubmit={create} className="space-y-10" noValidate>
          <Section index={1} title="Stack">
            <ChoiceGroup
              label="Language"
              value={language}
              options={languages}
              onChange={chooseLanguage}
            />
            <ChoiceGroup
              label="Framework"
              value={framework}
              options={frameworks}
              onChange={chooseFramework}
            />
            <ChoiceGroup
              label="Build tool"
              value={buildTool}
              options={buildTools}
              onChange={setBuildTool}
            />
            {template && (
              <div className="flex items-start gap-3 rounded-lg border border-line bg-panel p-3">
                <StackMark logo={template.logo} name={template.name} />
                <div className="min-w-0">
                  <p className="font-medium text-ink">{template.name}</p>
                  {template.description && (
                    <p className="mt-0.5 text-sm text-ink-2">
                      {template.description}
                    </p>
                  )}
                </div>
              </div>
            )}
          </Section>

          <Section index={2} title="Name">
            <Input
              label="Service name"
              id="service-name"
              value={name}
              autoComplete="off"
              spellCheck={false}
              className="font-mono"
              onChange={(e) =>
                setName(
                  e.target.value
                    .toLowerCase()
                    .replace(/[^a-z0-9-]/g, "")
                    .slice(0, 20),
                )
              }
              onBlur={() => setNameTouched(true)}
              hint="3 to 20 characters: lowercase letters, numbers and hyphens. Also the repository name."
              error={
                nameTouched && !nameValid
                  ? "Use 3 to 20 lowercase letters, numbers or hyphens."
                  : undefined
              }
              required
            />
            <Textarea
              label="Description"
              id="service-description"
              value={description}
              maxLength={255}
              onChange={(e) => setDescription(e.target.value)}
              hint="Optional. Shown on GitHub and in the service list."
            />
          </Section>

          <Section index={3} title="Options">
            {optionsError ? (
              <ErrorAlert
                error={optionsError}
                title="Could not load this template's options"
              />
            ) : !options ? (
              <p
                role="status"
                className="flex items-center gap-2 text-sm text-ink-2"
              >
                <Loader2 className="size-4 animate-spin" /> Loading options
              </p>
            ) : (
              <TemplateOptionsForm
                options={options}
                variables={variables}
                features={features}
                onVariablesChange={setVariables}
                onFeaturesChange={setFeatures}
              />
            )}
            {optionErrors.length > 0 && (
              <ul className="space-y-1 text-sm text-bad">
                {optionErrors.map((err) => (
                  <li key={err}>{err}</li>
                ))}
              </ul>
            )}
          </Section>

          <Section index={4} title="Repository">
            <RepositoryOptionsForm
              value={repository}
              onChange={setRepository}
              branchError={repositoryErrors[0]}
            />
          </Section>

          <div className="space-y-4 border-t border-line pt-6">
            <DestinationNotice
              workspace={activeWorkspace}
              githubLogin={destinationLogin}
              loading={destinationLoading}
              serviceName={name}
              demo={demoDestination}
            />
            <ErrorAlert error={createError} />
            {githubMissing && activeWorkspace && (
              <Link
                href={`/workspaces/${activeWorkspace.id}`}
                className="text-sm font-medium text-cyan hover:underline"
              >
                Connect GitHub in workspace settings
              </Link>
            )}
            <div className="flex items-center gap-3">
              <Button
                type="submit"
                size="lg"
                isLoading={creating}
                disabled={!destinationReady}
              >
                Create service
              </Button>
              <Link href="/services" className={buttonClasses("ghost", "lg")}>
                Cancel
              </Link>
            </div>
          </div>
        </form>

        <aside aria-label="Repository preview" className="xl:sticky xl:top-6">
          <div className="sheet overflow-hidden rounded-lg border border-line">
            <div className="space-y-4 p-5 sm:p-6">
              <div>
                <p className="text-sm text-ink-3">Repository</p>
                <p className="break-all font-mono text-lg font-medium text-ink">
                  {destinationLogin ? `github.com/${destinationLogin}/` : ""}
                  <span className={cn(nameValid ? "text-cyan" : "text-ink-3")}>
                    {demoDestination
                      ? demoRepositoryName(name)
                      : name || "service-name"}
                  </span>
                </p>
              </div>
              <ServicePreview kind="service" request={previewRequest} />
            </div>
            <dl className="grid grid-cols-2 border-t-2 border-ink/80 bg-panel/85 sm:grid-cols-4">
              <Cell label="Template" value={template?.name ?? "None"} />
              <Cell
                label="Language"
                value={formatIdentifier(language) || "None"}
              />
              <Cell
                label="Framework"
                value={formatIdentifier(framework) || "None"}
              />
              <Cell
                label="Options"
                value={
                  chosen.length
                    ? chosen.map((c) => c.option).join(", ")
                    : "Defaults"
                }
              />
            </dl>
          </div>
        </aside>
      </div>
    </Page>
  );
}

function Section({
  index,
  title,
  children,
}: {
  index: number;
  title: string;
  children: React.ReactNode;
}) {
  return (
    <fieldset className="space-y-5">
      <legend className="mb-5 flex items-baseline gap-3">
        <span className="tabular font-condensed text-3xl font-extrabold leading-none text-cyan">
          {index}
        </span>
        <span className="font-condensed text-3xl font-bold leading-none text-ink">
          {title}
        </span>
      </legend>
      {children}
    </fieldset>
  );
}

function ChoiceGroup({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: string;
  options: string[];
  onChange: (value: string) => void;
}) {
  const name = `choice-${label.toLowerCase().replace(/\s+/g, "-")}`;
  return (
    <div role="radiogroup" aria-label={label} className="space-y-2">
      <p className="text-[13px] font-medium text-ink">{label}</p>
      <div className="flex flex-wrap gap-2">
        {options.map((opt) => (
          <label
            key={opt}
            className={cn(
              "relative inline-flex h-10 cursor-pointer items-center rounded-[5px] border px-4 text-sm transition-colors has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-cyan",
              value === opt
                ? "border-cyan bg-cyan-wash font-semibold text-ink shadow-[inset_0_0_0_1px_var(--cyan)]"
                : "border-line bg-panel text-ink-2 hover:border-line-strong hover:text-ink",
            )}
          >
            <input
              type="radio"
              name={name}
              value={opt}
              checked={value === opt}
              onChange={() => onChange(opt)}
              className="sr-only"
            />
            {formatIdentifier(opt)}
          </label>
        ))}
      </div>
    </div>
  );
}

function Cell({
  label,
  value,
  mono,
}: {
  label: string;
  value: string;
  mono?: boolean;
}) {
  return (
    <div className="min-w-0 border-b border-r border-line px-4 py-3 last:border-r-0 [&:nth-child(2)]:border-r-0 sm:[&:nth-child(2)]:border-r sm:border-b-0">
      <dt className="text-xs text-ink-3">{label}</dt>
      <dd
        className={cn(
          "mt-0.5 truncate text-sm font-medium text-ink",
          mono && "font-mono text-[13px]",
        )}
        title={value}
      >
        {value}
      </dd>
    </div>
  );
}
