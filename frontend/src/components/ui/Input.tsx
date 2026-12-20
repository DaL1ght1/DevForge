import React from "react";
import { cn } from "@/lib/utils";

export interface InputProps extends React.InputHTMLAttributes<HTMLInputElement> {
  label?: string;
  error?: string;
  hint?: string;
  leftIcon?: React.ReactNode;
  rightIcon?: React.ReactNode;
}

export const fieldClasses =
  "w-full rounded-[5px] border border-line bg-panel px-3 text-sm text-ink placeholder:text-ink-3 transition-colors hover:border-line-strong focus:border-cyan focus:outline-none focus-visible:outline-none focus:ring-2 focus:ring-cyan/25 disabled:cursor-not-allowed disabled:opacity-55";

export function FieldLabel({
  htmlFor,
  required,
  children,
}: {
  htmlFor?: string;
  required?: boolean;
  children: React.ReactNode;
}) {
  return (
    <label htmlFor={htmlFor} className="block text-[13px] font-medium text-ink">
      {children}
      {required && (
        <span className="ml-1 text-ink-3" aria-hidden>
          required
        </span>
      )}
    </label>
  );
}

export function FieldMessage({
  id,
  error,
  hint,
}: {
  id: string;
  error?: string;
  hint?: string;
}) {
  if (error)
    return (
      <p id={id} className="text-[13px] text-bad">
        {error}
      </p>
    );
  if (hint)
    return (
      <p id={id} className="text-[13px] text-ink-3">
        {hint}
      </p>
    );
  return null;
}

export const Input = React.forwardRef<HTMLInputElement, InputProps>(
  (
    { className, label, error, hint, leftIcon, rightIcon, id, ...props },
    ref,
  ) => {
    const generated = React.useId();
    const inputId = id || props.name || generated;
    const messageId = `${inputId}-message`;

    return (
      <div className="w-full space-y-1.5">
        {label && (
          <FieldLabel htmlFor={inputId} required={props.required}>
            {label}
          </FieldLabel>
        )}
        <div className="relative flex items-center">
          {leftIcon && (
            <span className="pointer-events-none absolute left-3 flex text-ink-3">
              {leftIcon}
            </span>
          )}
          <input
            id={inputId}
            ref={ref}
            aria-invalid={error ? true : undefined}
            aria-describedby={error || hint ? messageId : undefined}
            className={cn(
              fieldClasses,
              "h-10",
              error && "border-bad focus:border-bad focus:ring-bad/25",
              leftIcon && "pl-9",
              rightIcon && "pr-9",
              className,
            )}
            {...props}
          />
          {rightIcon && (
            <span className="absolute right-3 flex text-ink-3">
              {rightIcon}
            </span>
          )}
        </div>
        <FieldMessage id={messageId} error={error} hint={hint} />
      </div>
    );
  },
);

Input.displayName = "Input";
