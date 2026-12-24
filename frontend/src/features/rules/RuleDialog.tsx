import { Info } from "lucide-react";
import { useState, type FormEvent } from "react";
import { ApiProblem } from "@/api/problem";
import { button, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SEVERITIES } from "@/features/alerts/queries";
import { ParamFields } from "./ParamFields";
import {
  editable,
  paramsOf,
  TYPE_NAMES,
  useRuleWrite,
  type Param,
  type Rule,
  type RuleType,
} from "./queries";

const NAME_MAX = 120;

type Props = {
  /** Absent when creating. */
  rule?: Rule;
  types: RuleType[];
  reload: () => Promise<{ data?: Rule[]; error: unknown }>;
  onClose: () => void;
};

function paramError(p: Param, value: string, badInput: boolean) {
  if (value === "" && !badInput && !p.required) return;
  const n = Number(value);
  const whole = p.type === "integer";
  const fits =
    value !== "" &&
    (!whole || Number.isInteger(n)) &&
    n >= (p.minimum ?? -Infinity) &&
    n <= (p.maximum ?? Infinity);
  if (fits) return;
  const range =
    p.minimum !== undefined && p.maximum !== undefined ? ` from ${p.minimum} to ${p.maximum}` : "";
  return `Enter a ${whole ? "whole number" : "number"}${range}.`;
}

type Edits = {
  type?: Rule["type"];
  name?: string;
  severity?: Rule["severity"];
  params: Record<string, string>;
};

const word = (s: string) => s.charAt(0) + s.slice(1).toLowerCase();

/** What differs between the rule first opened and the one now loaded, one sentence a field. */
function changesBetween(before: Rule, now: Rule, params: Param[], edits: Edits) {
  const lines: string[] = [];
  const compare = (was: unknown, is: unknown, said: string, typed: string | undefined) => {
    if (JSON.stringify(was) === JSON.stringify(is)) return;
    const mine = typed === undefined ? "" : ` You ${typed ? `entered ${typed}` : "left it empty"}.`;
    lines.push(said + mine);
  };
  compare(before.name, now.name, `Name is now “${now.name}”.`, edits.name && `“${edits.name}”`);
  compare(
    before.severity,
    now.severity,
    `Severity is now ${word(now.severity)}.`,
    edits.severity && word(edits.severity),
  );
  for (const p of params) {
    const unit = p.unit ? ` ${p.unit}` : "";
    const is = now.params[p.key] ?? p.default;
    const typed = edits.params[p.key];
    compare(
      before.params[p.key] ?? p.default,
      is,
      `${p.label} is now ${is === undefined ? "not set" : `${JSON.stringify(is)}${unit}`}.`,
      typed && `${typed}${unit}`,
    );
  }
  compare(
    before.enabled,
    now.enabled,
    `The rule is now ${now.enabled ? "enabled" : "disabled"}.`,
    undefined,
  );
  return lines;
}

export function RuleDialog({ rule, types, reload, onClose }: Props) {
  // Copies, so a background refetch cannot slip a colleague's version under what is on screen.
  const [opened] = useState(rule);
  const [base, setBase] = useState(rule);
  const [reloading, setReloading] = useState(false);
  const [reloadError, setReloadError] = useState<unknown>();
  // Only what was typed is kept, so after a reload the untouched fields show the newer rule.
  const [edits, setEdits] = useState<Edits>({ params: {} });
  const [errors, setErrors] = useState<Record<string, string>>({});
  const write = useRuleWrite();
  const stale = write.error instanceof ApiProblem && write.error.status === 409;

  const type = base?.type ?? edits.type;
  const ruleType = types.find((t) => t.code === type);
  const name = edits.name ?? base?.name ?? "";
  const severity = edits.severity ?? base?.severity ?? "MEDIUM";
  const params = paramsOf(ruleType);
  const values = Object.fromEntries(
    params.map((p) => {
      const saved = base ? base.params[p.key] : p.default;
      return [p.key, edits.params[p.key] ?? String(saved ?? "")];
    }),
  );
  const unsupported = !params.every(editable);

  const changes = opened && base ? changesBetween(opened, base, params, edits) : [];

  async function reloadRule() {
    setReloading(true);
    const { data, error } = await reload();
    setReloading(false);
    setReloadError(error ?? undefined);
    if (error) return;
    setBase(data?.find((r) => r.id === base?.id) ?? base);
    write.reset();
  }

  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const found: Record<string, string> = {};
    if (!type) found.type = "Choose a type.";
    const trimmed = name.trim();
    if (!trimmed || trimmed.length > NAME_MAX)
      found.name = `Give a name of 1 to ${NAME_MAX} characters.`;
    for (const p of params) {
      // An unreadable number reads as "", which must not pass for "use the default".
      const input = e.currentTarget.elements.namedItem(p.key) as HTMLInputElement;
      const error = paramError(p, values[p.key]!, input.validity.badInput);
      if (error) found[p.key] = error;
    }
    setErrors(found);
    if (!type || Object.keys(found).length > 0) return;

    const body = {
      name: trimmed,
      severity,
      params: Object.fromEntries(
        params.filter((p) => values[p.key] !== "").map((p) => [p.key, Number(values[p.key])]),
      ),
    };
    write.mutate(
      base
        ? { id: base.id, body: { ...body, enabled: base.enabled, version: base.version } }
        : { body: { ...body, type } },
      { onSuccess: onClose },
    );
  }

  return (
    <Dialog
      open
      onClose={onClose}
      title={rule ? "Edit rule" : "Create rule"}
      description="Changes apply to new events only."
    >
      <form onSubmit={submit} noValidate className="flex flex-col gap-4">
        {rule ? (
          <dl className="flex gap-4">
            <dt className="text-text-muted">Type</dt>
            <dd>{TYPE_NAMES[rule.type]}</dd>
          </dl>
        ) : (
          <Field label="Type" error={errors.type}>
            {(p) => (
              <select
                {...p}
                className={inputClass}
                value={type ?? ""}
                onChange={(e) => {
                  setEdits({ ...edits, type: e.target.value as Rule["type"], params: {} });
                  setErrors({});
                }}
              >
                <option value="" disabled>
                  Choose a type
                </option>
                {types.map((t) => (
                  <option key={t.code} value={t.code}>
                    {TYPE_NAMES[t.code]}
                  </option>
                ))}
              </select>
            )}
          </Field>
        )}
        <Field label="Name" error={errors.name}>
          {(p) => (
            <input
              {...p}
              maxLength={NAME_MAX}
              className={inputClass}
              value={name}
              onChange={(e) => setEdits({ ...edits, name: e.target.value })}
            />
          )}
        </Field>
        <Field label="Severity">
          {(p) => (
            <select
              {...p}
              className={inputClass}
              value={severity}
              onChange={(e) => setEdits({ ...edits, severity: e.target.value as Rule["severity"] })}
            >
              {SEVERITIES.map((s) => (
                <option key={s} value={s}>
                  {word(s)}
                </option>
              ))}
            </select>
          )}
        </Field>
        <ParamFields
          params={params}
          values={values}
          errors={errors}
          onChange={(key, value) =>
            setEdits({ ...edits, params: { ...edits.params, [key]: value } })
          }
        />
        {ruleType && (
          <p className="flex gap-2 text-sm text-text-2">
            <Info className="mt-0.5 size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
            <span>
              A violation of this rule {ruleType.affectsTrust ? "lowers" : "does not lower"} the
              supplier's trust score.
            </span>
          </p>
        )}
        {/* Always there, or screen readers miss what is put into it; the margin hides the empty gap. */}
        <div role="status" className="empty:-mt-4">
          {changes.length > 0 && (
            <div className="rounded-inner bg-bg-sunken px-4 py-3 text-sm text-text-2">
              <p className="font-medium text-warning">
                This rule was changed while you had it open.
              </p>
              <ul className="list-disc pl-5">
                {changes.map((line) => (
                  <li key={line}>{line}</li>
                ))}
              </ul>
            </div>
          )}
        </div>
        {reloadError != null && <ProblemNotice problem={reloadError} />}
        {write.error && <ProblemNotice problem={write.error} />}
        {stale && (
          <button
            type="button"
            className={`${button.small} w-fit`}
            onClick={() => void reloadRule()}
          >
            Reload the rule
          </button>
        )}
        <div className="flex justify-end gap-2">
          <button type="button" className={button.secondary} onClick={onClose}>
            Cancel
          </button>
          <button
            type="submit"
            className={button.primary}
            disabled={write.isPending || reloading || unsupported}
          >
            {rule ? "Save rule" : "Create rule"}
          </button>
        </div>
      </form>
    </Dialog>
  );
}
