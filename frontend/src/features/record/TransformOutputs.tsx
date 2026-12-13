import { Plus, Trash2 } from "lucide-react";
import { useId } from "react";
import { button, inputClass } from "@/ui/controls";
import { UNITS } from "./fields";
import {
  addOutputBlockedReason,
  distinctMaterials,
  MAX_OUTPUT_MATERIALS,
  newRow,
  type OutputRow,
  type RowErrors,
} from "./transform";

type Props = {
  rows: OutputRow[];
  onChange: (rows: OutputRow[]) => void;
  suggestions: string[];
  errors: Record<string, RowErrors>;
  error?: string;
};

export function TransformOutputs({ rows, onChange, suggestions, errors, error }: Props) {
  const listId = useId();
  const reasonId = useId();
  const blocked = addOutputBlockedReason(rows);
  const edit = (key: string, patch: Partial<OutputRow>) =>
    onChange(rows.map((r) => (r.key === key ? { ...r, ...patch } : r)));

  return (
    <section aria-labelledby="out-h" className="flex flex-col gap-3">
      <div className="flex items-baseline justify-between">
        <h2 id="out-h" className="text-md leading-6 font-medium">
          Outputs
        </h2>
        <span className="text-sm text-text-muted">
          {distinctMaterials(rows).length} of {MAX_OUTPUT_MATERIALS} materials
        </span>
      </div>
      <datalist id={listId}>
        {suggestions.map((m) => (
          <option key={m} value={m} />
        ))}
      </datalist>
      {rows.map((r) => (
        <div key={r.key} className="flex flex-col gap-1">
          <div className="grid grid-cols-[minmax(0,1fr)_120px_88px_32px] items-center gap-2">
            <input
              aria-label="Material"
              placeholder="Material"
              list={listId}
              className={inputClass}
              value={r.material}
              aria-invalid={Boolean(errors[r.key]?.material)}
              onChange={(e) => edit(r.key, { material: e.target.value })}
            />
            <input
              aria-label="Quantity"
              placeholder="Quantity"
              inputMode="decimal"
              className={`${inputClass} font-mono text-sm`}
              value={r.quantity}
              aria-invalid={Boolean(errors[r.key]?.quantity)}
              onChange={(e) => edit(r.key, { quantity: e.target.value })}
            />
            <select
              aria-label="Unit"
              className={inputClass}
              value={r.unit}
              onChange={(e) => edit(r.key, { unit: e.target.value })}
            >
              {UNITS.map((u) => (
                <option key={u}>{u}</option>
              ))}
            </select>
            <button
              type="button"
              aria-label="Remove output"
              disabled={rows.length === 1}
              onClick={() => onChange(rows.filter((x) => x.key !== r.key))}
              className="grid size-8 place-items-center rounded-control text-text-muted hover:bg-muted hover:text-text disabled:opacity-50"
            >
              <Trash2 className="size-4" strokeWidth={1.5} aria-hidden="true" />
            </button>
          </div>
          {(errors[r.key]?.material || errors[r.key]?.quantity) && (
            <p className="text-sm text-negative">
              {errors[r.key]?.material ?? errors[r.key]?.quantity}
            </p>
          )}
        </div>
      ))}
      <div className="flex items-center gap-3">
        <button
          type="button"
          className={button.small}
          disabled={Boolean(blocked)}
          aria-describedby={blocked ? reasonId : undefined}
          onClick={() => onChange([...rows, newRow(rows.at(-1)?.unit)])}
        >
          <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
          Add output
        </button>
        {blocked && (
          <span id={reasonId} className="text-sm text-text-muted">
            {blocked}
          </span>
        )}
      </div>
      {error && <p className="text-sm text-negative">{error}</p>}
    </section>
  );
}
