"use client";

import { useState } from "react";
import { Globe, Lock, X } from "lucide-react";
import {
  FieldLabel,
  FieldMessage,
  Input,
  fieldClasses,
} from "@/components/ui/Input";
import { Select } from "@/components/ui/Select";
import { addTopics, LICENSES, MAX_TOPICS } from "@/lib/repositoryOptions";
import { cn } from "@/lib/utils";
import type { RepositoryOptions } from "@/types/api";

export function RepositoryOptionsForm({
  value,
  onChange,
  branchError,
}: {
  value: RepositoryOptions;
  onChange: (next: RepositoryOptions) => void;
  branchError?: string;
}) {
  const set = <K extends keyof RepositoryOptions>(
    key: K,
    v: RepositoryOptions[K],
  ) => onChange({ ...value, [key]: v });
  const branch = value.defaultBranch.trim() || "main";

  return (
    <div className="space-y-5">
      <div
        role="radiogroup"
        aria-label="Visibility"
        className="grid gap-2 sm:grid-cols-2"
      >
        <Choice
          selected={value.visibility === "private"}
          onSelect={() => set("visibility", "private")}
          icon={<Lock className="size-4" />}
          label="Private"
          description="Only people with access to the GitHub account see it"
        />
        <Choice
          selected={value.visibility === "public"}
          onSelect={() => set("visibility", "public")}
          icon={<Globe className="size-4" />}
          label="Public"
          description="Anyone on the internet can see the code"
        />
      </div>

      <div className="grid gap-4 sm:grid-cols-2">
        <Input
          label="Default branch"
          id="repository-branch"
          value={value.defaultBranch}
          placeholder="main"
          autoComplete="off"
          spellCheck={false}
          className="font-mono"
          maxLength={100}
          onChange={(e) => set("defaultBranch", e.target.value)}
          error={branchError}
        />
        <Select
          label="License"
          id="repository-license"
          value={value.license}
          onChange={(e) => set("license", e.target.value)}
          options={[{ value: "", label: "No license" }, ...LICENSES]}
          hint="Added as LICENSE unless the template already has one."
        />
      </div>

      <TopicsField topics={value.topics} onChange={(t) => set("topics", t)} />

      <div className="space-y-2">
        <Toggle
          checked={value.protectDefaultBranch}
          onChange={(v) => set("protectDefaultBranch", v)}
          label={`Protect ${branch}`}
          description="Changes need a pull request with one approval; force pushes and deletion are blocked. On free GitHub plans this only works for public repositories."
        />
        <Toggle
          checked={value.codeOwners}
          onChange={(v) => set("codeOwners", v)}
          label="Make workspace admins code owners"
          description="Writes a CODEOWNERS file with the GitHub accounts your workspace owners and admins have linked."
        />
      </div>
    </div>
  );
}

function TopicsField({
  topics,
  onChange,
}: {
  topics: string[];
  onChange: (topics: string[]) => void;
}) {
  const [draft, setDraft] = useState("");
  const commit = () => {
    if (!draft.trim()) return;
    onChange(addTopics(topics, draft));
    setDraft("");
  };
  const full = topics.length >= MAX_TOPICS;

  return (
    <div className="space-y-1.5">
      <FieldLabel htmlFor="repository-topics">Topics</FieldLabel>
      <div
        className={cn(
          fieldClasses,
          "flex min-h-10 flex-wrap items-center gap-1.5 px-2 py-1.5 focus-within:border-cyan focus-within:ring-2 focus-within:ring-cyan/25",
        )}
      >
        {topics.map((t) => (
          <span
            key={t}
            className="inline-flex items-center gap-1 rounded-full bg-cyan-wash px-2 py-0.5 font-mono text-xs text-ink"
          >
            {t}
            <button
              type="button"
              aria-label={`Remove topic ${t}`}
              onClick={() => onChange(topics.filter((x) => x !== t))}
              className="rounded-full text-ink-3 hover:text-ink"
            >
              <X className="size-3" />
            </button>
          </span>
        ))}
        <input
          id="repository-topics"
          value={draft}
          disabled={full}
          placeholder={topics.length ? "" : "java, payments"}
          aria-describedby="repository-topics-message"
          onChange={(e) => {
            const v = e.target.value;
            if (v.includes(",")) {
              onChange(addTopics(topics, v));
              setDraft("");
            } else {
              setDraft(v);
            }
          }}
          onKeyDown={(e) => {
            if (e.key === "Enter") {
              e.preventDefault();
              commit();
            } else if (e.key === "Backspace" && !draft && topics.length) {
              onChange(topics.slice(0, -1));
            }
          }}
          onBlur={commit}
          className="min-w-24 flex-1 bg-transparent font-mono text-sm outline-none placeholder:text-ink-3"
        />
      </div>
      <FieldMessage
        id="repository-topics-message"
        hint={
          full
            ? `GitHub allows ${MAX_TOPICS} topics.`
            : "Press Enter or type a comma to add one. Lowercase letters, numbers and hyphens."
        }
      />
    </div>
  );
}

function Choice({
  selected,
  onSelect,
  icon,
  label,
  description,
}: {
  selected: boolean;
  onSelect: () => void;
  icon: React.ReactNode;
  label: string;
  description: string;
}) {
  return (
    <button
      type="button"
      role="radio"
      aria-checked={selected}
      onClick={onSelect}
      className={cn(
        "flex items-start gap-3 rounded-lg border p-3 text-left transition-colors",
        selected
          ? "border-cyan bg-cyan-wash"
          : "border-line bg-panel hover:border-line-strong",
      )}
    >
      <span className={cn("mt-0.5", selected ? "text-cyan" : "text-ink-3")}>
        {icon}
      </span>
      <span>
        <span className="block text-sm font-medium text-ink">{label}</span>
        <span className="block text-xs text-ink-2">{description}</span>
      </span>
    </button>
  );
}

function Toggle({
  checked,
  onChange,
  label,
  description,
}: {
  checked: boolean;
  onChange: (v: boolean) => void;
  label: string;
  description: string;
}) {
  return (
    <label className="flex cursor-pointer items-start gap-3 rounded-lg border border-line bg-panel p-3 hover:border-line-strong">
      <input
        type="checkbox"
        checked={checked}
        onChange={(e) => onChange(e.target.checked)}
        className="mt-0.5 size-4 accent-[var(--color-cyan)]"
      />
      <span>
        <span className="block text-sm font-medium text-ink">{label}</span>
        <span className="block text-xs text-ink-2">{description}</span>
      </span>
    </label>
  );
}
