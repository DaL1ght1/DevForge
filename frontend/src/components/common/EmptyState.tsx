import React from "react";
import { cn } from "@/lib/utils";

export interface EmptyStateProps {
  icon?: React.ReactNode;
  title: string;
  description: string;
  action?: React.ReactNode;
  className?: string;
}

export function EmptyState({
  icon,
  title,
  description,
  action,
  className,
}: EmptyStateProps) {
  return (
    <div
      className={cn(
        "sheet relative flex flex-col items-start gap-4 overflow-hidden rounded-lg border border-dashed border-line-strong px-8 py-12 sm:px-12",
        className,
      )}
    >
      {icon && <div className="text-cyan">{icon}</div>}
      <div className="max-w-md space-y-2">
        <h2 className="font-condensed text-3xl font-bold leading-none text-ink">
          {title}
        </h2>
        <p className="text-[15px] leading-relaxed text-ink-2">{description}</p>
      </div>
      {action}
    </div>
  );
}
