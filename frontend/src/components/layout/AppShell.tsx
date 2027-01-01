"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import {
  Boxes,
  LayoutTemplate,
  LogOut,
  Menu,
  Network,
  Plus,
  RefreshCw,
  Search,
  Users,
  X,
} from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { CommandPalette } from "@/components/layout/CommandPalette";
import { LogoMark, Wordmark } from "@/components/layout/Logo";
import { ThemeToggle } from "@/components/layout/ThemeToggle";
import { NotificationBell } from "@/components/layout/NotificationBell";
import { DemoBanner } from "@/components/layout/DemoBanner";
import { WorkspaceSwitcher } from "@/components/layout/WorkspaceSwitcher";
import { buttonClasses } from "@/components/ui/Button";
import { templatesApi } from "@/lib/api/templates";
import { cn } from "@/lib/utils";

const PUBLIC_PATHS = [
  "/login",
  "/register",
  "/oauth2/callback",
  "/complete-signup",
];

const NAV = [
  { href: "/services", label: "Services", icon: Boxes },
  { href: "/applications", label: "Applications", icon: Network },
  { href: "/templates", label: "Templates", icon: LayoutTemplate },
  { href: "/workspaces", label: "Workspaces", icon: Users },
];

export function AppShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const { user, isLoading } = useAuth();
  const [paletteOpen, setPaletteOpen] = useState(false);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setPaletteOpen((open) => !open);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  const isPublic = PUBLIC_PATHS.some((p) => pathname.startsWith(p));
  if (isPublic)
    return (
      <>
        <DemoBanner signedIn={false} />
        {children}
      </>
    );

  if (isLoading || !user) {
    return (
      <div className="grid min-h-screen place-items-center" aria-busy>
        <LogoMark className="size-10 motion-safe:animate-pulse" />
      </div>
    );
  }

  return (
    <div className="min-h-screen lg:pl-64">
      <Sidebar onSearch={() => setPaletteOpen(true)} />
      <MobileBar onSearch={() => setPaletteOpen(true)} />
      <DemoBanner signedIn />
      {children}
      <CommandPalette
        open={paletteOpen}
        onClose={() => setPaletteOpen(false)}
      />
    </div>
  );
}

function isActive(pathname: string, href: string) {
  return pathname === href || pathname.startsWith(`${href}/`);
}

function NavLinks({ onNavigate }: { onNavigate?: () => void }) {
  const pathname = usePathname();
  return (
    <ul className="space-y-0.5">
      {NAV.map(({ href, label, icon: Icon }) => {
        const active = isActive(pathname, href);
        return (
          <li key={href}>
            <Link
              href={href}
              onClick={onNavigate}
              aria-current={active ? "page" : undefined}
              className={cn(
                "relative flex h-9 items-center gap-3 rounded-[5px] px-3 text-[15px] transition-colors",
                active
                  ? "bg-raised font-semibold text-ink"
                  : "text-ink-2 hover:bg-raised/60 hover:text-ink",
              )}
            >
              {active && (
                <span
                  aria-hidden
                  className="absolute inset-y-2 -left-4 w-[3px] rounded-r bg-signal"
                />
              )}
              <Icon
                className={cn("size-4", active ? "text-cyan" : "text-ink-3")}
              />
              {label}
            </Link>
          </li>
        );
      })}
    </ul>
  );
}

function SearchButton({ onSearch }: { onSearch: () => void }) {
  return (
    <button
      type="button"
      onClick={onSearch}
      className="flex h-9 w-full items-center gap-2.5 rounded-[5px] border border-line bg-canvas px-3 text-sm text-ink-3 hover:border-line-strong hover:text-ink-2"
    >
      <Search className="size-4" />
      <span className="flex-1 text-left">Search or jump to</span>
      <kbd className="rounded border border-line px-1.5 font-sans text-[11px] text-ink-3">
        Ctrl K
      </kbd>
    </button>
  );
}

function AccountFooter() {
  const { user, logout } = useAuth();
  const [syncing, setSyncing] = useState(false);
  const [syncMessage, setSyncMessage] = useState<string | null>(null);

  const sync = async () => {
    setSyncing(true);
    setSyncMessage(null);
    try {
      const r = await templatesApi.sync();
      setSyncMessage(
        `${r.synchronizedTemplates} updated, ${r.unchanged} unchanged${r.failed ? `, ${r.failed} failed` : ""}`,
      );
    } catch (error) {
      setSyncMessage(error instanceof Error ? error.message : "Sync failed");
    } finally {
      setSyncing(false);
    }
  };

  if (!user) return null;
  const initials = (
    user.firstName?.[0] ??
    user.username[0] ??
    "?"
  ).toUpperCase();

  return (
    <div className="space-y-3 border-t border-line pt-4">
      {user.role === "ADMIN" && (
        <div>
          <button
            type="button"
            onClick={sync}
            disabled={syncing}
            className="flex h-8 w-full items-center gap-2.5 rounded-[5px] px-3 text-sm text-ink-2 hover:bg-raised hover:text-ink disabled:opacity-60"
          >
            <RefreshCw
              className={cn("size-4 text-ink-3", syncing && "animate-spin")}
            />
            {syncing ? "Syncing templates" : "Sync templates"}
          </button>
          <p role="status" className="px-3 text-xs text-ink-3">
            {syncMessage}
          </p>
        </div>
      )}
      <div className="flex items-center gap-2">
        <Link
          href="/profile"
          className="flex min-w-0 flex-1 items-center gap-2.5 rounded-[5px] p-1.5 hover:bg-raised"
        >
          <span className="grid size-8 shrink-0 place-items-center rounded-full bg-cyan-wash text-sm font-semibold text-cyan">
            {initials}
          </span>
          <span className="min-w-0 leading-tight">
            <span className="block truncate text-sm font-medium text-ink">
              {user.firstName
                ? `${user.firstName} ${user.lastName ?? ""}`.trim()
                : user.username}
            </span>
            <span className="block truncate text-xs text-ink-3">
              {user.role === "ADMIN" ? "Admin" : "Developer"}
            </span>
          </span>
        </Link>
        <NotificationBell placement="sidebar" />
        <ThemeToggle />
        <button
          type="button"
          onClick={() => logout()}
          aria-label="Sign out"
          title="Sign out"
          className="inline-flex size-8 items-center justify-center rounded-[5px] text-ink-3 hover:bg-raised hover:text-ink"
        >
          <LogOut className="size-4" />
        </button>
      </div>
    </div>
  );
}

function SidebarBody({
  onSearch,
  onNavigate,
}: {
  onSearch: () => void;
  onNavigate?: () => void;
}) {
  return (
    <div className="flex h-full flex-col gap-6 px-4 py-5">
      <Link
        href="/services"
        onClick={onNavigate}
        className="flex items-center gap-2.5 px-1"
      >
        <LogoMark className="size-7" />
        <Wordmark />
      </Link>
      <WorkspaceSwitcher />
      <div className="space-y-2">
        <Link
          href="/services/new"
          onClick={onNavigate}
          className={buttonClasses("primary", "md", "w-full justify-start")}
        >
          <Plus className="size-4" />
          New service
        </Link>
        <SearchButton onSearch={onSearch} />
      </div>
      <nav aria-label="Main">
        <NavLinks onNavigate={onNavigate} />
      </nav>
      <div className="mt-auto">
        <AccountFooter />
      </div>
    </div>
  );
}

function Sidebar({ onSearch }: { onSearch: () => void }) {
  return (
    <aside className="fixed inset-y-0 left-0 z-30 hidden w-64 border-r border-line bg-panel lg:block">
      <SidebarBody onSearch={onSearch} />
    </aside>
  );
}

function MobileBar({ onSearch }: { onSearch: () => void }) {
  const ref = useRef<HTMLDialogElement>(null);
  const pathname = usePathname();

  useEffect(() => {
    ref.current?.close();
  }, [pathname]);

  return (
    <header className="sticky top-0 z-30 flex h-14 items-center gap-3 border-b border-line bg-panel/95 px-4 backdrop-blur lg:hidden">
      <button
        type="button"
        onClick={() => ref.current?.showModal()}
        aria-label="Open menu"
        className="-ml-1 inline-flex size-9 items-center justify-center rounded-[5px] text-ink-2 hover:bg-raised"
      >
        <Menu className="size-5" />
      </button>
      <Link href="/services" className="flex items-center gap-2">
        <LogoMark className="size-6" />
        <Wordmark />
      </Link>
      <span className="ml-auto" />
      <NotificationBell placement="header" />
      <button
        type="button"
        onClick={onSearch}
        aria-label="Search"
        className="inline-flex size-9 items-center justify-center rounded-[5px] text-ink-2 hover:bg-raised"
      >
        <Search className="size-5" />
      </button>
      <dialog
        ref={ref}
        closedby="any"
        aria-label="Menu"
        className="modal m-0 h-dvh max-h-none w-72 max-w-[85vw] border-r border-line bg-panel p-0 text-ink"
      >
        <button
          type="button"
          onClick={() => ref.current?.close()}
          aria-label="Close menu"
          className="absolute right-3 top-4 inline-flex size-8 items-center justify-center rounded-[5px] text-ink-3 hover:bg-raised"
        >
          <X className="size-4" />
        </button>
        <SidebarBody
          onSearch={onSearch}
          onNavigate={() => ref.current?.close()}
        />
      </dialog>
    </header>
  );
}
