import { Badge } from "@/components/ui/Badge";
import { cn } from "@/lib/utils";
import type { AppTemplateResponse } from "@/types/api";

const SOURCE = {
  BUILTIN: "Built-in",
  UPLOAD: "Uploaded",
  GITHUB: "From GitHub",
};

export function TemplateTags({
  template,
  className,
}: {
  template: AppTemplateResponse;
  className?: string;
}) {
  const own = template.sourceType && template.sourceType !== "BUILTIN";
  return (
    <div className={cn("flex flex-wrap items-center gap-1.5", className)}>
      <Badge size="sm" variant="outline" className="font-mono">
        {String(template.framework).toLowerCase().replaceAll("_", " ")}
      </Badge>
      <Badge size="sm" variant="outline" className="font-mono">
        {String(template.buildTool).toLowerCase().replaceAll("_", " ")}
      </Badge>
      {template.sourceType && (
        <Badge size="sm" variant="secondary">
          {SOURCE[template.sourceType]}
        </Badge>
      )}
      {own && template.visibility === "PRIVATE" && (
        <Badge size="sm" variant="default">
          Private
        </Badge>
      )}
      {own && template.visibility === "REVIEW" && (
        <Badge size="sm" variant="warning">
          In review
        </Badge>
      )}
      {own && template.visibility === "PUBLIC" && (
        <Badge size="sm" variant="info">
          Public
        </Badge>
      )}
    </div>
  );
}
