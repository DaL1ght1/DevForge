"use client";

import { useId } from "react";
import { ChevronsUpDown } from "lucide-react";
import { usePathname, useRouter } from "next/navigation";
import { useWorkspace } from "@/context/WorkspaceContext";
import { cn } from "@/lib/utils";

export function WorkspaceSwitcher({ className }: { className?: string }) {
  const id = useId();
  const router = useRouter();
  const pathname = usePathname();
  const { workspaces, activeWorkspace, setActiveWorkspaceId } = useWorkspace();

  if (workspaces.length === 0) return null;

  const personal = workspaces.filter((w) => w.type === "PERSONAL");
  const organizations = workspaces.filter((w) => w.type === "ORGANIZATION");

  return (
    <div className={cn("space-y-1", className)}>
      <label htmlFor={id} className="block px-1 text-xs text-ink-3">
        Workspace
      </label>
      <div className="relative">
        <select
          id={id}
          name="workspace"
          value={activeWorkspace?.id ?? ""}
          onChange={(e) => {
            setActiveWorkspaceId(e.target.value);
            if (pathname.startsWith("/workspaces/")) {
              router.push(`/workspaces/${e.target.value}`);
            }
          }}
          className="h-10 w-full appearance-none truncate rounded-[5px] border border-line bg-canvas pl-3 pr-8 text-sm font-semibold text-ink hover:border-line-strong focus:border-cyan focus:outline-none"
        >
          <optgroup label="Personal">
            {personal.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name}
              </option>
            ))}
          </optgroup>
          {organizations.length > 0 && (
            <optgroup label="Organizations">
              {organizations.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name}
                </option>
              ))}
            </optgroup>
          )}
        </select>
        <ChevronsUpDown
          aria-hidden
          className="pointer-events-none absolute right-2.5 top-1/2 size-4 -translate-y-1/2 text-ink-3"
        />
      </div>
    </div>
  );
}
