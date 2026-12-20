import React from "react";
import { cn } from "@/lib/utils";
import { FieldLabel, FieldMessage, fieldClasses } from "@/components/ui/Input";

export interface SelectOption {
  value: string;
  label: string;
  description?: string;
}

export interface SelectProps extends React.SelectHTMLAttributes<HTMLSelectElement> {
  label?: string;
  error?: string;
  hint?: string;
  options?: SelectOption[];
}

export const Select = React.forwardRef<HTMLSelectElement, SelectProps>(
  ({ className, label, error, hint, id, options, children, ...props }, ref) => {
    const generated = React.useId();
    const selectId = id || props.name || generated;
    const messageId = `${selectId}-message`;

    return (
      <div className="w-full space-y-1.5">
        {label && (
          <FieldLabel htmlFor={selectId} required={props.required}>
            {label}
          </FieldLabel>
        )}
        <select
          id={selectId}
          ref={ref}
          aria-invalid={error ? true : undefined}
          aria-describedby={error || hint ? messageId : undefined}
          className={cn(
            fieldClasses,
            "h-10 pr-8",
            error && "border-bad",
            className,
          )}
          {...props}
        >
          {options
            ? options.map((opt) => (
                <option key={opt.value} value={opt.value}>
                  {opt.label}
                </option>
              ))
            : children}
        </select>
        <FieldMessage id={messageId} error={error} hint={hint} />
      </div>
    );
  },
);

Select.displayName = "Select";
