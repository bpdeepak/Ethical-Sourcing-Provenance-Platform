import { Check, Eye, X } from "lucide-react";
import { useState } from "react";
import { ApiProblem } from "@/api/problem";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { useAlertWrite, type Alert } from "./queries";

const NOTE_MAX = 2000;

type Props = { alert: Alert; reload: () => Promise<{ isError: boolean }> };

export function AlertActions({ alert, reload }: Props) {
  // Lives above the open/finished switch, so a reload never throws away what was typed.
  const [note, setNote] = useState("");
  const [error, setError] = useState<string>();
  const write = useAlertWrite(alert.id);
  const { status, version } = alert;
  const finished = status === "RESOLVED" || status === "DISMISSED";
  const stale = write.error instanceof ApiProblem && write.error.status === 409;

  function close(kind: "resolve" | "dismiss") {
    const trimmed = note.trim();
    setError(trimmed ? undefined : "Write a note first.");
    if (trimmed) {
      write.mutate({ kind, version, note: trimmed }, { onSuccess: () => setNote("") });
    }
  }

  const problem = write.error && (
    <>
      <ProblemNotice problem={write.error} />
      {stale && (
        <button
          type="button"
          className={`${button.small} w-fit`}
          onClick={() => void reload().then((r) => !r.isError && write.reset())}
        >
          Reload the alert
        </button>
      )}
    </>
  );

  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="decide">
      <h2 id="decide" className="font-medium">
        {finished ? "Decision" : "Decide"}
      </h2>
      {finished ? (
        <>
          <Note label="Note" text={alert.note ?? "No note was left."} />
          {note.trim() && !write.isPending && <Note label="Your note was not saved" text={note} />}
          {problem}
        </>
      ) : (
        <>
          {status === "OPEN" && (
            <div className="flex flex-col gap-2 border-b border-hairline pb-4">
              <button
                type="button"
                className={`${button.secondary} w-fit`}
                disabled={write.isPending}
                onClick={() => write.mutate({ kind: "acknowledge", version })}
              >
                <Eye className="size-4" strokeWidth={1.5} aria-hidden="true" />
                Acknowledge
              </button>
              <p className="text-sm text-text-muted">
                Acknowledge to show that you are looking into it. No note needed.
              </p>
            </div>
          )}
          <Field
            label="Note"
            error={error}
            hint="Needed to resolve or dismiss. Stays with the alert."
          >
            {(props) => (
              <textarea
                {...props}
                rows={4}
                maxLength={NOTE_MAX}
                value={note}
                onChange={(e) => setNote(e.target.value)}
                className={`${inputClass} h-auto py-2`}
              />
            )}
          </Field>
          {problem}
          <div className="flex gap-2">
            <button
              type="button"
              className={button.primary}
              disabled={write.isPending}
              onClick={() => close("resolve")}
            >
              <Check className="size-4" strokeWidth={1.5} aria-hidden="true" />
              Resolve
            </button>
            <button
              type="button"
              className={button.secondary}
              disabled={write.isPending}
              onClick={() => close("dismiss")}
            >
              <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
              Dismiss
            </button>
          </div>
        </>
      )}
    </section>
  );
}

function Note({ label, text }: { label: string; text: string }) {
  return (
    <div>
      <div className="text-sm text-text-muted">{label}</div>
      <p className="whitespace-pre-wrap">{text}</p>
    </div>
  );
}
