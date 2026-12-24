import { Info } from "lucide-react";
import { useId, useState, type FormEvent, type ReactNode } from "react";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import type { Outcome } from "./queries";

const SUMMARY_MAX = 2000;
const WARNING =
  "Closing is final. A failed audit lowers the supplier's trust score and can ban the supplier.";

export type CloseDraft = { outcome?: Outcome; summary: string };

type Props = {
  critical: boolean;
  draft: CloseDraft;
  onChange: (draft: CloseDraft) => void;
  onConfirm: (outcome: Outcome, summary: string) => void;
  busy: boolean;
  problem: ReactNode;
};

export function CloseAudit({ critical, draft, onChange, onConfirm, busy, problem }: Props) {
  const [errors, setErrors] = useState<{ outcome?: string; summary?: string }>({});
  // The outcome the dialog was opened for.
  const [confirming, setConfirming] = useState<Outcome>();
  const why = useId();
  const summary = draft.summary.trim();
  const outcome = critical && draft.outcome === "PASSED" ? undefined : draft.outcome;
  // Forgotten, not hidden, so the dialog cannot come back without another submit.
  if (confirming && confirming !== outcome) setConfirming(undefined);

  function submit(e: FormEvent) {
    e.preventDefault();
    const next = {
      outcome: outcome ? undefined : "Choose an outcome.",
      summary: summary ? undefined : "Write a summary first.",
    };
    setErrors(next);
    setConfirming(next.summary ? undefined : outcome);
  }

  const choice = (value: Outcome, label: string) => (
    <label className="flex items-center gap-3 rounded-control border border-hairline-strong px-3 py-2 has-checked:border-accent has-disabled:opacity-60">
      <input
        type="radio"
        name="outcome"
        className="accent-accent"
        checked={outcome === value}
        disabled={critical && value === "PASSED"}
        aria-describedby={critical && value === "PASSED" ? why : undefined}
        onChange={() => onChange({ ...draft, outcome: value })}
      />
      {label}
    </label>
  );

  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="close-audit">
      <h2 id="close-audit" className="font-medium">
        Close the audit
      </h2>
      <form noValidate onSubmit={submit} className="flex flex-col gap-4">
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-2 font-medium">Outcome</legend>
          {choice("PASSED", "Passed")}
          {critical && (
            <p id={why} className="text-sm text-text-muted">
              Not available: an audit with a critical finding cannot pass.
            </p>
          )}
          {choice("FAILED", "Failed")}
          {errors.outcome && <p className="text-sm text-negative">{errors.outcome}</p>}
        </fieldset>
        <Field
          label="Summary"
          error={errors.summary}
          hint="The supplier reads this once the audit is closed."
        >
          {(props) => (
            <textarea
              {...props}
              rows={4}
              maxLength={SUMMARY_MAX}
              value={draft.summary}
              onChange={(e) => onChange({ ...draft, summary: e.target.value })}
              className={`${inputClass} h-auto py-2`}
            />
          )}
        </Field>
        <p className="flex gap-2 text-sm text-text-2">
          <Info className="mt-0.5 size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
          {WARNING}
        </p>
        {problem}
        <button type="submit" className={`${button.primary} w-fit`} disabled={busy}>
          Close audit
        </button>
      </form>
      <Dialog
        open={confirming !== undefined && confirming === outcome}
        onClose={() => setConfirming(undefined)}
        title="Close this audit?"
        description={WARNING}
      >
        <div className="flex justify-end gap-2">
          <button
            type="button"
            className={button.secondary}
            onClick={() => setConfirming(undefined)}
          >
            Go back
          </button>
          <button
            type="button"
            className={button.primary}
            onClick={() => {
              setConfirming(undefined);
              if (confirming) onConfirm(confirming, summary);
            }}
          >
            {confirming === "PASSED" ? "Close as passed" : "Close as failed"}
          </button>
        </div>
      </Dialog>
    </section>
  );
}
