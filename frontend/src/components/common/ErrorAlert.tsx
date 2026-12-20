import React from "react";
import { cn } from "@/lib/utils";
import { CircleAlert } from "lucide-react";
import { ApiClientError } from "@/lib/api/client";

export interface ErrorAlertProps {
  error: Error | string | null | undefined;
  className?: string;
  title?: string;
}

export function ErrorAlert({ error, className, title }: ErrorAlertProps) {
  if (!error) return null;

  const isClientError = error instanceof ApiClientError;
  const message = typeof error === "string" ? error : error.message;
  const validationErrors = isClientError ? error.validationErrors : undefined;
  const heading =
    title ||
    (isClientError && error.status === 429
      ? "Slow down"
      : isClientError
        ? error.error || "Request failed"
        : "Something went wrong");

  return (
    <div
      role="alert"
      className={cn(
        "flex gap-3 rounded-md border border-bad/35 border-l-4 border-l-bad bg-bad-wash px-4 py-3 text-sm",
        className,
      )}
    >
      <CircleAlert className="mt-0.5 size-4 shrink-0 text-bad" aria-hidden />
      <div className="min-w-0 space-y-1">
        <p className="font-semibold text-ink">{heading}</p>
        <p className="leading-relaxed text-ink-2">{message}</p>
        {validationErrors && Object.keys(validationErrors).length > 0 && (
          <ul className="mt-2 space-y-0.5 text-ink-2">
            {Object.entries(validationErrors).map(([field, msg]) => (
              <li key={field}>
                <code className="font-mono text-[12px] text-ink">{field}</code>{" "}
                {msg}
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}
