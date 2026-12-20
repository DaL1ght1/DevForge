import { cn } from "@/lib/utils";

const STAGES = ["Requested", "Generating", "On GitHub"];

function progress(status: string): {
  reached: number;
  working: boolean;
  failed: boolean;
} {
  switch (status) {
    case "PENDING":
      return { reached: 0, working: true, failed: false };
    case "CREATING":
      return { reached: 1, working: true, failed: false };
    case "PUSHED":
    case "DEPLOYED":
      return { reached: 2, working: false, failed: false };
    case "FAILED":
      return { reached: 1, working: false, failed: true };
    default:
      return { reached: 2, working: false, failed: false };
  }
}

export function ProvisionLine({
  status,
  className,
}: {
  status: string;
  className?: string;
}) {
  const { reached, working, failed } = progress(status);
  const removing = status === "DELETING";

  return (
    <ol
      aria-label="Provisioning progress"
      className={cn("grid grid-cols-3", className)}
    >
      {STAGES.map((label, i) => {
        const done = i < reached || (i === reached && !working && !failed);
        const current = i === reached && (working || failed);
        const segmentDone = i < reached;
        const segmentActive = i === reached && working && i < STAGES.length - 1;
        return (
          <li
            key={label}
            aria-current={current ? "step" : undefined}
            className="relative pt-7"
          >
            {i < STAGES.length - 1 && (
              <span
                aria-hidden
                className={cn(
                  "absolute left-3 right-0 top-[9px] h-[2px]",
                  segmentDone ? "bg-ok" : segmentActive ? "tracing" : "bg-line",
                )}
              />
            )}
            <span
              aria-hidden
              className={cn(
                "absolute left-0 top-0 grid size-5 place-items-center rounded-full border-2 bg-canvas",
                done && "border-ok bg-ok",
                current && working && "border-signal",
                current && failed && "border-bad bg-bad",
                !done && !current && "border-line-strong",
                removing && "border-line-strong bg-canvas",
              )}
            >
              {current && working && (
                <span className="size-2 rounded-full bg-signal motion-safe:animate-pulse" />
              )}
            </span>
            <span
              className={cn(
                "block text-sm",
                done && "font-medium text-ink",
                current && working && "font-semibold text-signal-text",
                current && failed && "font-semibold text-bad",
                !done && !current && "text-ink-3",
              )}
            >
              {current && failed ? `${label} failed` : label}
            </span>
          </li>
        );
      })}
    </ol>
  );
}
