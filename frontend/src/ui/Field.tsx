import { useId, type ReactNode } from "react";

type Props = {
  label: string;
  error?: string;
  hint?: string;
  children: (props: {
    id: string;
    "aria-invalid": boolean;
    "aria-describedby"?: string;
  }) => ReactNode;
};

/** Label, control and error message wired together for assistive tech. */
export function Field({ label, error, hint, children }: Props) {
  const id = useId();
  const noteId = error || hint ? `${id}-note` : undefined;
  return (
    <div className="flex flex-col gap-2">
      <label htmlFor={id} className="font-medium">
        {label}
      </label>
      {children({ id, "aria-invalid": Boolean(error), "aria-describedby": noteId })}
      {error ? (
        <p id={noteId} className="text-sm text-negative">
          {error}
        </p>
      ) : (
        hint && (
          <p id={noteId} className="text-sm text-text-muted">
            {hint}
          </p>
        )
      )}
    </div>
  );
}
