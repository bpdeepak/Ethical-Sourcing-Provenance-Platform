import { useState } from "react";
import { useAuth } from "react-oidc-context";
import { useSession } from "@/auth/useSession";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { materialLabel } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { usePreferences, useSavePreferences, type Preference } from "./queries";

const SEVERITIES = ["LOW", "MEDIUM", "HIGH", "CRITICAL"] as const;

export function EmailSettings() {
  const { data, error, refetch } = usePreferences();
  if (data) return <EmailForm initial={data} />;
  if (error) return <ProblemNotice problem={error} onRetry={() => void refetch()} />;
  return <p className="text-text-2">Loading email settings</p>;
}

// Separate so that a later refetch cannot overwrite what the reader is choosing.
function EmailForm({ initial }: { initial: Preference }) {
  const officer = useSession().user.roles.includes("officer");
  const address = useAuth().user?.profile.email;
  const [emailEnabled, setEmailEnabled] = useState(initial.emailEnabled);
  const [minSeverity, setMinSeverity] = useState(initial.minSeverity ?? "HIGH");
  const save = useSavePreferences();

  function submit(e: React.FormEvent) {
    e.preventDefault();
    save.mutate({ emailEnabled, minSeverity: officer ? minSeverity : null });
  }

  return (
    <form
      onSubmit={submit}
      onChange={() => !save.isPending && save.reset()}
      className={`${cardClass} flex flex-col gap-4 p-5`}
      aria-labelledby="email-h"
    >
      <h2 id="email-h" className="text-md leading-6 font-medium">
        Email
      </h2>
      <div className="flex items-start gap-3 text-sm">
        <input
          id="email-enabled"
          type="checkbox"
          className="mt-0.5 size-4 accent-accent"
          aria-describedby={address ? "email-address" : undefined}
          checked={emailEnabled}
          onChange={(e) => setEmailEnabled(e.target.checked)}
        />
        <div className="min-w-0">
          <label htmlFor="email-enabled">Also send notifications by email</label>
          {address && (
            <p id="email-address" className="break-words text-text-muted">
              To {address}
            </p>
          )}
        </div>
      </div>
      {officer && (
        <Field label="Minimum severity for alert emails">
          {(p) => (
            <select
              {...p}
              className={inputClass}
              disabled={!emailEnabled}
              value={minSeverity}
              onChange={(e) => setMinSeverity(e.target.value as typeof minSeverity)}
            >
              {SEVERITIES.map((s) => (
                <option key={s} value={s}>
                  {materialLabel(s)}
                </option>
              ))}
            </select>
          )}
        </Field>
      )}
      {save.error && <ProblemNotice problem={save.error} />}
      <div className="flex items-center gap-3">
        <button type="submit" className={button.secondary} disabled={save.isPending}>
          Save
        </button>
        <span role="status" className="text-sm text-text-muted">
          {save.isSuccess && "Saved"}
        </span>
      </div>
    </form>
  );
}
