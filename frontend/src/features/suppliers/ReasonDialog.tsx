import { useState } from "react";
import { button, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { REASON_MAX, reasonError } from "./model";

type Props = {
  open: boolean;
  title: string;
  description: string;
  pending: boolean;
  problem?: unknown;
  onSubmit: (reason: string) => void;
  onClose: () => void;
};

/** Collects the 1 to 500 character reason that reject, ban and reinstate require. */
export function ReasonDialog({
  open,
  title,
  description,
  pending,
  problem,
  onSubmit,
  onClose,
}: Props) {
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string>();

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const problem = reasonError(reason);
    setError(problem);
    if (!problem) onSubmit(reason.trim());
  }

  return (
    <Dialog open={open} onClose={onClose} title={title} description={description}>
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        <Field label="Reason" error={error}>
          {(props) => (
            <textarea
              {...props}
              value={reason}
              maxLength={REASON_MAX}
              rows={3}
              onChange={(e) => setReason(e.target.value)}
              className={`${inputClass} h-auto py-2`}
            />
          )}
        </Field>
        {problem != null && <ProblemNotice problem={problem} />}
        <div className="flex justify-end gap-2">
          <button type="button" className={button.secondary} onClick={onClose}>
            Cancel
          </button>
          <button type="submit" className={button.primary} disabled={pending}>
            Confirm
          </button>
        </div>
      </form>
    </Dialog>
  );
}
