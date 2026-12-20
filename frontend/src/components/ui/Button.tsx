import React from "react";
import { cn } from "@/lib/utils";
import { Loader2 } from "lucide-react";

export interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: "primary" | "secondary" | "danger" | "ghost" | "outline";
  size?: "sm" | "md" | "lg";
  isLoading?: boolean;
}

const variants = {
  primary:
    "bg-signal text-signal-ink font-semibold hover:bg-signal-strong active:translate-y-px shadow-[inset_0_-2px_0_rgb(0_0_0/0.18)]",
  secondary:
    "bg-raised text-ink border border-line hover:border-line-strong hover:bg-panel",
  outline:
    "bg-transparent text-ink border border-line hover:border-line-strong hover:bg-raised",
  ghost: "bg-transparent text-ink-2 hover:text-ink hover:bg-raised",
  danger:
    "bg-transparent text-bad border border-bad/50 hover:bg-bad-wash hover:border-bad",
};

const sizes = {
  sm: "h-8 px-3 text-[13px] gap-1.5",
  md: "h-10 px-4 text-sm gap-2",
  lg: "h-12 px-6 text-[15px] gap-2.5",
};

export function buttonClasses(
  variant: NonNullable<ButtonProps["variant"]> = "primary",
  size: NonNullable<ButtonProps["size"]> = "md",
  className?: string,
) {
  return cn(
    "inline-flex items-center justify-center rounded-[5px] font-medium whitespace-nowrap select-none transition-[background-color,border-color,color] duration-150 disabled:opacity-45 disabled:pointer-events-none",
    variants[variant],
    sizes[size],
    className,
  );
}

export const Button = React.forwardRef<HTMLButtonElement, ButtonProps>(
  (
    {
      className,
      variant = "primary",
      size = "md",
      isLoading = false,
      disabled,
      children,
      type = "button",
      ...props
    },
    ref,
  ) => (
    <button
      ref={ref}
      type={type}
      disabled={disabled || isLoading}
      aria-busy={isLoading || undefined}
      className={buttonClasses(variant, size, className)}
      {...props}
    >
      {isLoading && <Loader2 className="size-4 animate-spin" aria-hidden />}
      {children}
    </button>
  ),
);

Button.displayName = "Button";
