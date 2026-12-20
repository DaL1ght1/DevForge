import { cn } from "@/lib/utils";
import type { ProgressStage } from "@/lib/liveEvents";

const STAGES = [
  "Requested",
  "Rendering files",
  "Creating repository",
  "Pushing",
  "On GitHub",
];

const STAGE_INDEX: Record<ProgressStage, number> = {
  RENDERING: 1,
  CREATING_REPOSITORY: 2,
  PUSHING: 3,
};

function progress(
  status: string,
  stage?: ProgressStage | null,
): { reached: number; working: boolean; failed: boolean } {
  const known = stage ? STAGE_INDEX[stage] : undefined;
  switch (status) {
    case "PENDING":
      return { reached: known ?? 0, working: true, failed: false };
    case "CREATING":
      return { reached: known ?? 1, working: true, failed: false };
    case "FAILED":
      return { reached: known ?? 1, working: false, failed: true };
    default:
      return { reached: STAGES.length - 1, working: false, failed: false };
  }
}

export function ProvisionLine({
  status,
  stage,
  className,
}: {
  status: string;
  stage?: ProgressStage | null;
  className?: string;
}) {
  const { reached, working, failed } = progress(status, stage);
  const last = STAGES.length - 1;

  return (
    <ol
      aria-label="Provisioning progress"
      className={cn("grid grid-cols-5 gap-x-1", className)}
    >
      {STAGES.map((label, i) => {
        const done = i < reached || (i === reached && !working && !failed);
        const current = i === reached && (working || failed);
        return (
          <li
            key={label}
            aria-current={current ? "step" : undefined}
            className="relative pt-7"
          >
            {i < last && (
              <span
                aria-hidden
                className={cn(
                  "absolute left-3 right-0 top-[9px] h-[2px]",
                  i < reached
                    ? "bg-ok"
                    : i === reached && working
                      ? "tracing"
                      : "bg-line",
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
              )}
            >
              {current && working && (
                <span className="size-2 rounded-full bg-signal motion-safe:animate-pulse" />
              )}
            </span>
            <span
              className={cn(
                "block pr-2 text-sm leading-snug",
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
