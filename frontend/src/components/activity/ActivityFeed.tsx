"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import {
  Boxes,
  Download,
  GitBranch,
  KeySquare,
  LayoutTemplate,
  Loader2,
  Network,
  UserRound,
  Users,
} from "lucide-react";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { Button, buttonClasses } from "@/components/ui/Button";
import { Tone, describe, groupByDay } from "@/lib/activity";
import { cn } from "@/lib/utils";
import type {
  AuditEvent,
  AuditFeed,
  AuditFilter,
  AuditResource,
} from "@/types/api";

const ICONS: Record<AuditResource, typeof Boxes> = {
  WORKSPACE: Users,
  MEMBER: UserRound,
  GITHUB: GitBranch,
  SERVICE: Boxes,
  APPLICATION: Network,
  TEMPLATE: LayoutTemplate,
  TOKEN: KeySquare,
};

const TONES: Record<Tone, string> = {
  neutral: "border-line-strong text-ink-3",
  ok: "border-ok/50 bg-ok-wash text-ok",
  bad: "border-bad/50 bg-bad-wash text-bad",
  warn: "border-warn/50 bg-warn-wash text-warn",
};

const RESOURCE_FILTERS: { id: AuditResource | undefined; label: string }[] = [
  { id: undefined, label: "Everything" },
  { id: "SERVICE", label: "Services" },
  { id: "APPLICATION", label: "Applications" },
  { id: "TEMPLATE", label: "Templates" },
  { id: "MEMBER", label: "Members" },
  { id: "GITHUB", label: "GitHub" },
];

const timeFormat = new Intl.DateTimeFormat(undefined, { timeStyle: "short" });
const fullFormat = new Intl.DateTimeFormat(undefined, {
  dateStyle: "full",
  timeStyle: "medium",
});

interface Props {
  load: (filter: AuditFilter, cursor: string | null) => Promise<AuditFeed>;
  /** Shows the type and person filters plus export; for workspace admins. */
  controls?: { exportUrl: (filter: AuditFilter) => string };
  emptyText: string;
}

export function ActivityFeed({ load, controls, emptyText }: Props) {
  const [filter, setFilter] = useState<AuditFilter>({});
  const [actorInput, setActorInput] = useState("");
  const [events, setEvents] = useState<AuditEvent[]>([]);
  const [cursor, setCursor] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [more, setMore] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const loadRef = useRef(load);
  useEffect(() => {
    loadRef.current = load;
  });

  useEffect(() => {
    let cancelled = false;
    loadRef
      .current(filter, null)
      .then((feed) => {
        if (cancelled) return;
        setEvents(feed.items);
        setCursor(feed.nextCursor);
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
  }, [filter]);

  const applyFilter = (next: AuditFilter) => {
    setLoading(true);
    setFilter(next);
  };

  const loadMore = useCallback(async () => {
    if (!cursor) return;
    setMore(true);
    try {
      const feed = await loadRef.current(filter, cursor);
      setEvents((all) => [...all, ...feed.items]);
      setCursor(feed.nextCursor);
    } catch (err) {
      setError(err instanceof Error ? err : new Error(String(err)));
    } finally {
      setMore(false);
    }
  }, [cursor, filter]);

  return (
    <div className="space-y-4">
      {controls && (
        <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
          <div
            role="radiogroup"
            aria-label="Show"
            className="flex flex-wrap gap-1"
          >
            {RESOURCE_FILTERS.map((f) => (
              <button
                key={f.label}
                type="button"
                role="radio"
                aria-checked={filter.resourceType === f.id}
                onClick={() => applyFilter({ ...filter, resourceType: f.id })}
                className={cn(
                  "h-7 rounded-full border px-3 text-xs font-medium",
                  filter.resourceType === f.id
                    ? "border-ink bg-ink text-canvas"
                    : "border-line text-ink-2 hover:border-line-strong hover:text-ink",
                )}
              >
                {f.label}
              </button>
            ))}
          </div>
          <div className="flex items-center gap-2">
            <form
              onSubmit={(e) => {
                e.preventDefault();
                applyFilter({
                  ...filter,
                  actor: actorInput.trim() || undefined,
                });
              }}
            >
              <input
                type="search"
                aria-label="Filter by username"
                placeholder="Username"
                value={actorInput}
                onChange={(e) => {
                  setActorInput(e.target.value);
                  if (!e.target.value && filter.actor)
                    applyFilter({ ...filter, actor: undefined });
                }}
                className="h-8 w-36 rounded-[5px] border border-line bg-panel px-2.5 text-sm text-ink placeholder:text-ink-3 hover:border-line-strong focus:border-cyan focus:outline-none"
              />
            </form>
            <a
              href={controls.exportUrl(filter)}
              download
              className={buttonClasses("outline", "sm")}
            >
              <Download className="size-3.5" /> CSV
            </a>
          </div>
        </div>
      )}

      <ErrorAlert error={error} />

      {loading ? (
        <p className="flex items-center gap-2 text-sm text-ink-3">
          <Loader2 className="size-4 animate-spin" /> Loading activity
        </p>
      ) : events.length === 0 ? (
        <p className="rounded-lg border border-dashed border-line px-5 py-8 text-sm text-ink-2">
          {filter.resourceType || filter.actor
            ? "Nothing matches these filters."
            : emptyText}
        </p>
      ) : (
        <div className="space-y-6">
          {groupByDay(events).map((group) => (
            <section key={group.day} aria-label={group.day}>
              <h3 className="mb-2 text-xs font-medium text-ink-3">
                {group.day}
              </h3>
              <ol className="relative space-y-0 before:absolute before:bottom-3 before:left-[13px] before:top-3 before:w-px before:bg-line">
                {group.events.map((event) => (
                  <Entry key={event.id} event={event} />
                ))}
              </ol>
            </section>
          ))}
          {cursor && (
            <Button
              variant="outline"
              size="sm"
              disabled={more}
              onClick={loadMore}
            >
              {more ? "Loading" : "Show older"}
            </Button>
          )}
        </div>
      )}
    </div>
  );
}

function Entry({ event }: { event: AuditEvent }) {
  const d = describe(event);
  const Icon = ICONS[event.resourceType] ?? Boxes;
  return (
    <li className="relative flex gap-3 py-2">
      <span
        aria-hidden
        className={cn(
          "z-10 grid size-7 shrink-0 place-items-center rounded-full border bg-panel",
          TONES[d.tone],
        )}
      >
        <Icon className="size-3.5" />
      </span>
      <div className="min-w-0 flex-1 pt-0.5">
        <p className="break-words text-sm leading-snug text-ink-2">
          <span
            className={cn(
              "font-medium",
              event.actorName ? "text-ink" : "text-cyan",
            )}
          >
            {d.actor}
          </span>{" "}
          {d.verb}
          {d.target && (
            <>
              {" "}
              <span className="font-medium text-ink">{d.target}</span>
            </>
          )}
          {d.note && <span className="text-ink-3"> {d.note}</span>}
        </p>
      </div>
      <time
        dateTime={event.createdAt}
        title={fullFormat.format(new Date(event.createdAt))}
        className="tabular shrink-0 pt-0.5 text-xs text-ink-3"
      >
        {timeFormat.format(new Date(event.createdAt))}
      </time>
    </li>
  );
}
