import React from "react";
import { cn } from "@/lib/utils";

export interface BadgeProps extends React.HTMLAttributes<HTMLSpanElement> {
  variant?:
    | "default"
    | "secondary"
    | "success"
    | "warning"
    | "danger"
    | "info"
    | "outline";
  size?: "sm" | "md";
  pulse?: boolean;
}

const variants = {
  default: "bg-raised text-ink-2 border-line",
  secondary: "bg-transparent text-ink-3 border-line",
  success: "bg-ok-wash text-ok border-ok/30",
  warning: "bg-warn-wash text-warn border-warn/30",
  danger: "bg-bad-wash text-bad border-bad/30",
  info: "bg-cyan-wash text-cyan border-cyan/30",
  outline: "bg-transparent text-ink-2 border-line",
};

export function Badge({
  className,
  variant = "default",
  size = "md",
  pulse = false,
  children,
  ...props
}: BadgeProps) {
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-full border font-medium leading-none whitespace-nowrap",
        size === "sm"
          ? "h-5 px-2 text-[11px] gap-1"
          : "h-6 px-2.5 text-xs gap-1.5",
        variants[variant],
        className,
      )}
      {...props}
    >
      {pulse && (
        <span
          aria-hidden
          className="size-1.5 rounded-full bg-current motion-safe:animate-pulse"
        />
      )}
      {children}
    </span>
  );
}
