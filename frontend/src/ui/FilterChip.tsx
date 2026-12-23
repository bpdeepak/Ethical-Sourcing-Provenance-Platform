import { X } from "lucide-react";
import { button } from "./controls";

type Props = { prefix: string; name: string; clearLabel: string; onClear: () => void };

/** A filter that arrived from elsewhere on the page or another one; pressing it removes it. */
export function FilterChip({ prefix, name, clearLabel, onClear }: Props) {
  return (
    <button type="button" className={button.small} onClick={onClear}>
      {prefix} {name}
      <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
      <span className="sr-only">{clearLabel}</span>
    </button>
  );
}
