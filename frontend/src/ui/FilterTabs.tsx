import { materialLabel } from "./format";

type Props<T extends string> = {
  label: string;
  options: readonly T[];
  value: T | undefined;
  onChange: (value: T | undefined) => void;
  counts?: Partial<Record<T, number>>;
  /** For options whose wording is not the code itself. */
  labels?: Partial<Record<T, string>>;
};

/** Pill filter over status codes, with "All" (undefined) first. */
export function FilterTabs<T extends string>({
  label,
  options,
  value,
  onChange,
  counts,
  labels,
}: Props<T>) {
  return (
    <div
      role="group"
      aria-label={label}
      className="inline-flex gap-0.5 rounded-control border border-hairline-strong p-0.5"
    >
      {[undefined, ...options].map((o) => (
        <button
          key={o ?? "all"}
          type="button"
          aria-pressed={value === o}
          onClick={() => onChange(o)}
          className="h-8 rounded-control px-3 text-sm text-text-2 transition-colors duration-(--dur-fast) ease-(--ease) hover:text-text aria-pressed:bg-bg-sunken aria-pressed:text-text aria-pressed:shadow-[inset_0_0_0_1px_var(--hairline)]"
        >
          {o ? (labels?.[o] ?? materialLabel(o)) : "All"}
          {o && !!counts?.[o] && (
            <>
              {" "}
              <span className="text-text-muted">{counts[o]}</span>
            </>
          )}
        </button>
      ))}
    </div>
  );
}
