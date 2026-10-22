import {
  createContext,
  use,
  useId,
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from "react";

interface FieldContextValue {
  id: string;
  describedBy: string | undefined;
  invalid: boolean;
}

const FieldContext = createContext<FieldContextValue | null>(null);

function useField(): FieldContextValue {
  const field = use(FieldContext);
  if (field === null) {
    throw new Error("Field controls belong inside a <Field>");
  }
  return field;
}

/**
 * A labelled form control with optional help text and an error right below it.
 * <Field label="Password" hint="At least 12 characters"><Input type="password" /></Field>
 */
export function Field({ label, hint, error, children, className = "" }: {
  label: ReactNode;
  hint?: ReactNode;
  error?: string | null;
  children: ReactNode;
  className?: string;
}) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : undefined;
  const errorId = error ? `${id}-error` : undefined;
  const describedBy = [hintId, errorId].filter(Boolean).join(" ") || undefined;
  return (
    <FieldContext value={{ id, describedBy, invalid: Boolean(error) }}>
      <div className={`flex flex-col gap-1.5 ${className}`}>
        <label htmlFor={id} className="text-[0.8125rem] font-medium text-ink">
          {label}
        </label>
        {children}
        {hint ? (
          <p id={hintId} className="text-[0.8125rem] text-ink-3">
            {hint}
          </p>
        ) : null}
        {error ? (
          <p id={errorId} className="text-[0.8125rem] text-danger" role="alert">
            {error}
          </p>
        ) : null}
      </div>
    </FieldContext>
  );
}

export function Input(props: InputHTMLAttributes<HTMLInputElement>) {
  const field = useField();
  return (
    <input
      id={field.id}
      aria-describedby={field.describedBy}
      aria-invalid={field.invalid || undefined}
      {...props}
      className={`field ${props.className ?? ""}`}
    />
  );
}

export function TextArea(props: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const field = useField();
  return (
    <textarea
      id={field.id}
      aria-describedby={field.describedBy}
      aria-invalid={field.invalid || undefined}
      rows={3}
      {...props}
      className={`field resize-y ${props.className ?? ""}`}
    />
  );
}

export function Select(props: SelectHTMLAttributes<HTMLSelectElement>) {
  const field = useField();
  return (
    <select
      id={field.id}
      aria-describedby={field.describedBy}
      aria-invalid={field.invalid || undefined}
      {...props}
      className={`field ${props.className ?? ""}`}
    />
  );
}
