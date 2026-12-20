import { cn } from "@/lib/utils";
import { statusInfo } from "@/lib/applicationStatus";

const toneText = {
  live: "text-ok",
  working: "text-signal-text",
  failed: "text-bad",
  idle: "text-ink-3",
};

export function StatusMark({
  status,
  className,
}: {
  status: string;
  className?: string;
}) {
  const info = statusInfo(status);
  return (
    <span
      className={cn(
        "inline-flex items-center gap-2 text-sm font-medium",
        toneText[info.tone],
        className,
      )}
    >
      <span
        aria-hidden
        className="relative flex size-2.5 items-center justify-center"
      >
        {info.tone === "working" && (
          <span className="absolute inset-0 rounded-full bg-current opacity-40 motion-safe:animate-ping" />
        )}
        <span
          className={cn(
            "size-2.5 rounded-full",
            info.tone === "failed"
              ? "rotate-45 rounded-[1px] bg-current"
              : "bg-current",
            info.tone === "idle" && "border border-current bg-transparent",
          )}
        />
      </span>
      {info.label}
    </span>
  );
}
