import React from "react";
import { cn } from "@/lib/utils";
import { FieldLabel, FieldMessage, fieldClasses } from "@/components/ui/Input";

export interface TextareaProps extends React.TextareaHTMLAttributes<HTMLTextAreaElement> {
  label?: string;
  error?: string;
  hint?: string;
}

export const Textarea = React.forwardRef<HTMLTextAreaElement, TextareaProps>(
  ({ className, label, error, hint, id, ...props }, ref) => {
    const generated = React.useId();
    const textareaId = id || props.name || generated;
    const messageId = `${textareaId}-message`;

    return (
      <div className="w-full space-y-1.5">
        {label && (
          <FieldLabel htmlFor={textareaId} required={props.required}>
            {label}
          </FieldLabel>
        )}
        <textarea
          id={textareaId}
          ref={ref}
          aria-invalid={error ? true : undefined}
          aria-describedby={error || hint ? messageId : undefined}
          className={cn(
            fieldClasses,
            "min-h-24 py-2.5 leading-relaxed [field-sizing:content]",
            error && "border-bad",
            className,
          )}
          {...props}
        />
        <FieldMessage id={messageId} error={error} hint={hint} />
      </div>
    );
  },
);

Textarea.displayName = "Textarea";
