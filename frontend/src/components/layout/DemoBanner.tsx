"use client";

import { useEffect, useState } from "react";
import { usePathname } from "next/navigation";
import { FlaskConical } from "lucide-react";
import { DEMO_QUOTA_CHANGED, demoApi, type DemoQuota } from "@/lib/api/demo";
import { quotaLabel } from "@/lib/demo";
import { useDemo } from "@/lib/useDemo";
import { cn } from "@/lib/utils";

/** A hatched strip that marks the hosted demo, with the visitor's remaining allowance. */
export function DemoBanner({ signedIn }: { signedIn: boolean }) {
  const demo = useDemo();
  const pathname = usePathname();
  const [quota, setQuota] = useState<DemoQuota | null>(null);
  const enabled = !!demo?.enabled;

  useEffect(() => {
    if (!enabled || !signedIn) return;
    let cancelled = false;
    const load = () =>
      demoApi
        .quota()
        .then((value) => {
          if (!cancelled) setQuota(value);
        })
        .catch(() => {});
    load();
    window.addEventListener(DEMO_QUOTA_CHANGED, load);
    return () => {
      cancelled = true;
      window.removeEventListener(DEMO_QUOTA_CHANGED, load);
    };
  }, [enabled, signedIn, pathname]);

  if (!demo?.enabled) return null;
  const org = demo.githubOrg ?? "";
  const shown = signedIn ? quota : null;

  return (
    <div
      role="note"
      aria-label="Demo"
      className="demo-strip border-b border-warn/40 text-sm text-ink"
    >
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 px-4 py-2 sm:px-6">
        <p className="flex min-w-0 items-center gap-2">
          <FlaskConical className="size-4 shrink-0 text-warn" aria-hidden />
          <span>
            <strong className="font-semibold">Demo sandbox.</strong>{" "}
            Repositories are created in{" "}
            <a
              href={`https://github.com/${org}`}
              target="_blank"
              rel="noreferrer"
              className="font-mono font-medium underline underline-offset-2"
            >
              github.com/{org}
            </a>{" "}
            and archived after {demo.retentionHours} hours.
          </span>
        </p>
        {shown && (
          <span
            className={cn(
              "ml-auto rounded-full border px-2.5 py-0.5 font-mono text-xs tabular-nums",
              shown.remaining > 0
                ? "border-warn/50 bg-panel text-ink"
                : "border-bad/50 bg-bad-wash text-ink",
            )}
          >
            {quotaLabel(shown)}
          </span>
        )}
      </div>
    </div>
  );
}
