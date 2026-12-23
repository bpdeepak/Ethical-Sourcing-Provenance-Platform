import { Plus, Trash2 } from "lucide-react";
import { useState, type FormEvent, type ReactNode } from "react";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { formatWhen, materialLabel } from "@/ui/format";
import { SeverityBadge } from "@/ui/SeverityBadge";
import type { Finding, FindingDraft, NewFinding } from "./queries";

const MAX_FINDINGS = 50;
const TEXT_MAX = 2000;
const CATEGORIES = ["LABOUR", "HEALTH_SAFETY", "ENVIRONMENT", "TRACEABILITY", "OTHER"] as const;
const SEVERITIES = ["MINOR", "MAJOR", "CRITICAL"] as const;

const categoryLabel = (c: Finding["category"]) =>
  c === "HEALTH_SAFETY" ? "Health and safety" : materialLabel(c);

type ListProps = {
  findings: Finding[] | null | undefined;
  /** Absent when this reader may not remove. */
  onRemove?: (findingId: string) => void;
  busy: boolean;
  children?: ReactNode;
};

export function Findings({ findings, onRemove, busy, children }: ListProps) {
  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="findings">
      <div className="flex items-center justify-between gap-4">
        <h2 id="findings" className="font-medium">
          Findings
        </h2>
        {findings && (
          <span className="text-sm text-text-muted">
            {findings.length} {findings.length === 1 ? "finding" : "findings"}
          </span>
        )}
      </div>
      {!findings ? (
        <p className="text-text-2">Findings are shown once the audit is closed.</p>
      ) : findings.length === 0 ? (
        <p className="text-text-2">No findings recorded.</p>
      ) : (
        <ul className="divide-y divide-hairline">
          {findings.map((f) => (
            <li key={f.id} className="flex flex-col gap-1 py-3 first:pt-0 last:pb-0">
              <div className="flex items-center justify-between gap-4">
                <div className="flex flex-wrap items-center gap-4">
                  <SeverityBadge severity={f.severity} />
                  <span className="text-text-2">{categoryLabel(f.category)}</span>
                </div>
                {onRemove && (
                  <button
                    type="button"
                    aria-label={`Remove finding: ${f.description}`}
                    disabled={busy}
                    onClick={() => onRemove(f.id)}
                    className="grid size-8 shrink-0 place-items-center rounded-control text-text-muted hover:bg-muted hover:text-text disabled:opacity-50"
                  >
                    <Trash2 className="size-4" strokeWidth={1.5} aria-hidden="true" />
                  </button>
                )}
              </div>
              <p className="whitespace-pre-wrap">{f.description}</p>
              {f.evidence && <p className="text-sm text-text-muted">Evidence: {f.evidence}</p>}
              <p className="text-sm text-text-muted">Recorded {formatWhen(f.recordedAt)}</p>
            </li>
          ))}
        </ul>
      )}
      {children}
    </section>
  );
}

type FormProps = {
  count: number;
  draft: FindingDraft;
  onChange: (draft: FindingDraft) => void;
  onAdd: (finding: NewFinding) => void;
  busy: boolean;
  problem: ReactNode;
};

export function FindingForm({ count, draft, onChange, onAdd, busy, problem }: FormProps) {
  const [error, setError] = useState<string>();
  const set = (patch: Partial<FindingDraft>) => onChange({ ...draft, ...patch });

  function submit(e: FormEvent) {
    e.preventDefault();
    const description = draft.description.trim();
    setError(description ? undefined : "Say what you found.");
    if (!description) return;
    onAdd({ ...draft, description, evidence: draft.evidence.trim() || undefined });
  }

  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="add-finding">
      <h2 id="add-finding" className="font-medium">
        Add a finding
      </h2>
      {count >= MAX_FINDINGS ? (
        <p className="text-text-2">
          This audit holds {MAX_FINDINGS} findings, the most it can. Remove one to add another.
        </p>
      ) : (
        <form noValidate onSubmit={submit}>
          <fieldset disabled={busy} className="flex flex-col gap-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Category">
                {(props) => (
                  <select
                    {...props}
                    value={draft.category}
                    onChange={(e) => set({ category: e.target.value as Finding["category"] })}
                    className={inputClass}
                  >
                    {CATEGORIES.map((c) => (
                      <option key={c} value={c}>
                        {categoryLabel(c)}
                      </option>
                    ))}
                  </select>
                )}
              </Field>
              <Field label="Severity">
                {(props) => (
                  <select
                    {...props}
                    value={draft.severity}
                    onChange={(e) => set({ severity: e.target.value as Finding["severity"] })}
                    className={inputClass}
                  >
                    {SEVERITIES.map((s) => (
                      <option key={s} value={s}>
                        {materialLabel(s)}
                      </option>
                    ))}
                  </select>
                )}
              </Field>
            </div>
            <Field label="What you found" error={error}>
              {(props) => (
                <textarea
                  {...props}
                  rows={4}
                  maxLength={TEXT_MAX}
                  value={draft.description}
                  onChange={(e) => set({ description: e.target.value })}
                  className={`${inputClass} h-auto py-2`}
                />
              )}
            </Field>
            <Field
              label="Evidence (optional)"
              hint="Where the proof is kept, for example a document name or a photo number."
            >
              {(props) => (
                <input
                  {...props}
                  maxLength={TEXT_MAX}
                  value={draft.evidence}
                  onChange={(e) => set({ evidence: e.target.value })}
                  className={inputClass}
                />
              )}
            </Field>
            {problem}
            <button type="submit" className={`${button.secondary} w-fit`}>
              <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
              Add finding
            </button>
          </fieldset>
        </form>
      )}
    </section>
  );
}
