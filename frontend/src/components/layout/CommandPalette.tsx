"use client";

import { useRouter } from "next/navigation";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import {
  Boxes,
  LayoutTemplate,
  CornerDownLeft,
  LogOut,
  Network,
  Plus,
  Search,
  SunMoon,
  UserRound,
  Users,
} from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { useWorkspace } from "@/context/WorkspaceContext";
import { servicesApi } from "@/lib/api/services";
import { toggleScheme } from "@/lib/colorScheme";
import { cn } from "@/lib/utils";
import type { AppServiceResponse } from "@/types/api";

interface Command {
  id: string;
  group: string;
  label: string;
  hint?: string;
  icon: React.ComponentType<{ className?: string }>;
  run: () => void;
}

export function CommandPalette({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const listId = useId();
  const router = useRouter();
  const { logout } = useAuth();
  const { workspaces, activeWorkspace, setActiveWorkspaceId } = useWorkspace();
  const [query, setQuery] = useState("");
  const [active, setActive] = useState(0);
  const [services, setServices] = useState<AppServiceResponse[]>([]);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      dialog.showModal();
      queueMicrotask(() => {
        setQuery("");
        setActive(0);
      });
    }
    if (!open && dialog.open) dialog.close();
  }, [open]);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    const handle = () => onCloseRef.current();
    dialog.addEventListener("close", handle);
    return () => dialog.removeEventListener("close", handle);
  }, []);

  useEffect(() => {
    if (!open || !activeWorkspace) return;
    let cancelled = false;
    servicesApi
      .list(0, 50, activeWorkspace.id)
      .then((page) => {
        if (!cancelled) setServices(page.content ?? []);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [open, activeWorkspace]);

  const commands = useMemo<Command[]>(() => {
    const go = (href: string) => () => router.push(href);
    return [
      {
        id: "new-service",
        group: "Create",
        label: "New service",
        icon: Plus,
        run: go("/services/new"),
      },
      {
        id: "new-app",
        group: "Create",
        label: "New application",
        hint: "Several services in one repository",
        icon: Plus,
        run: go("/applications/new"),
      },
      {
        id: "services",
        group: "Go to",
        label: "Services",
        icon: Boxes,
        run: go("/services"),
      },
      {
        id: "applications",
        group: "Go to",
        label: "Applications",
        icon: Network,
        run: go("/applications"),
      },
      {
        id: "templates",
        group: "Go to",
        label: "Templates",
        hint: "Browse, upload and publish templates",
        icon: LayoutTemplate,
        run: go("/templates"),
      },
      {
        id: "workspaces",
        group: "Go to",
        label: "Workspaces",
        icon: Users,
        run: go("/workspaces"),
      },
      {
        id: "profile",
        group: "Go to",
        label: "Profile",
        icon: UserRound,
        run: go("/profile"),
      },
      ...services.map((s) => ({
        id: `service-${s.id}`,
        group: "Services",
        label: s.name,
        hint: s.description,
        icon: Boxes,
        run: go(`/services/${s.id}`),
      })),
      ...workspaces
        .filter((w) => w.id !== activeWorkspace?.id)
        .map((w) => ({
          id: `ws-${w.id}`,
          group: "Switch workspace",
          label: w.name,
          hint: w.type === "PERSONAL" ? "Personal" : "Organization",
          icon: Users,
          run: () => setActiveWorkspaceId(w.id),
        })),
      {
        id: "theme",
        group: "Preferences",
        label: "Toggle light or dark theme",
        icon: SunMoon,
        run: () => toggleScheme(),
      },
      {
        id: "logout",
        group: "Preferences",
        label: "Sign out",
        icon: LogOut,
        run: () => logout(),
      },
    ];
  }, [
    router,
    services,
    workspaces,
    activeWorkspace,
    setActiveWorkspaceId,
    logout,
  ]);

  const results = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) {
      const recent = new Set(
        services.slice(0, 5).map((s) => `service-${s.id}`),
      );
      return commands.filter((c) => c.group !== "Services" || recent.has(c.id));
    }
    return commands.filter(
      (c) =>
        c.label.toLowerCase().includes(q) ||
        c.group.toLowerCase().includes(q) ||
        (c.hint ?? "").toLowerCase().includes(q),
    );
  }, [commands, query, services]);

  const choose = (command: Command | undefined) => {
    if (!command) return;
    ref.current?.close();
    command.run();
  };

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setActive((i) => (results.length ? (i + 1) % results.length : 0));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setActive((i) =>
        results.length ? (i - 1 + results.length) % results.length : 0,
      );
    } else if (e.key === "Enter") {
      e.preventDefault();
      choose(results[active]);
    }
  };

  useEffect(() => {
    document
      .getElementById(`${listId}-${active}`)
      ?.scrollIntoView({ block: "nearest" });
  }, [active, listId]);

  let lastGroup = "";

  return (
    <dialog
      ref={ref}
      closedby="any"
      aria-label="Search and commands"
      className="modal mt-[12vh] mb-auto w-[calc(100%-2rem)] max-w-xl overflow-hidden rounded-lg border border-line-strong bg-panel p-0 text-ink shadow-[0_24px_60px_-20px_rgb(4_14_24/0.6)]"
    >
      <div className="flex items-center gap-3 border-b border-line px-4">
        <Search className="size-4 shrink-0 text-ink-3" aria-hidden />
        <input
          ref={inputRef}
          autoFocus
          role="combobox"
          aria-expanded="true"
          aria-controls={listId}
          aria-activedescendant={
            results.length ? `${listId}-${active}` : undefined
          }
          aria-autocomplete="list"
          aria-label="Search services, pages and commands"
          placeholder="Search services, pages and commands"
          value={query}
          onChange={(e) => {
            setQuery(e.target.value);
            setActive(0);
          }}
          onKeyDown={onKeyDown}
          className="h-14 flex-1 bg-transparent text-[15px] text-ink placeholder:text-ink-3 focus:outline-none focus-visible:outline-none"
        />
      </div>
      <ul
        id={listId}
        role="listbox"
        aria-label="Results"
        className="max-h-[50vh] overflow-y-auto p-2"
      >
        {results.length === 0 && (
          <li className="px-3 py-8 text-center text-sm text-ink-3">
            Nothing matches “{query}”.
          </li>
        )}
        {results.map((c, i) => {
          const header = c.group !== lastGroup ? c.group : null;
          lastGroup = c.group;
          const Icon = c.icon;
          return (
            <li key={c.id} role="presentation">
              {header && (
                <div
                  role="presentation"
                  className="px-3 pb-1 pt-3 text-xs font-medium text-ink-3"
                >
                  {header}
                </div>
              )}
              <div
                id={`${listId}-${i}`}
                role="option"
                aria-selected={i === active}
                onMouseMove={() => setActive(i)}
                onClick={() => choose(c)}
                className={cn(
                  "flex cursor-pointer items-center gap-3 rounded-[5px] px-3 py-2 text-sm",
                  i === active ? "bg-cyan-wash text-ink" : "text-ink-2",
                )}
              >
                <Icon
                  className={cn(
                    "size-4 shrink-0",
                    i === active ? "text-cyan" : "text-ink-3",
                  )}
                />
                <span className="truncate">{c.label}</span>
                {c.hint && (
                  <span className="truncate text-xs text-ink-3">{c.hint}</span>
                )}
                {i === active && (
                  <CornerDownLeft
                    className="ml-auto size-3.5 shrink-0 text-ink-3"
                    aria-hidden
                  />
                )}
              </div>
            </li>
          );
        })}
      </ul>
    </dialog>
  );
}
