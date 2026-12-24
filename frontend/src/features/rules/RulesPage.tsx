import { Pencil, Plus } from "lucide-react";
import { useState } from "react";
import { ApiProblem } from "@/api/problem";
import { button, cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { SeverityBadge } from "@/ui/SeverityBadge";
import { StatusBadge } from "@/ui/StatusBadge";
import {
  paramsOf,
  useRules,
  useRuleTypes,
  useRuleWrite,
  type Rule,
  type RuleType,
} from "./queries";
import { RuleDialog } from "./RuleDialog";

export function RulesPage() {
  const rules = useRules();
  const types = useRuleTypes();
  const toggle = useRuleWrite();
  // An id, not the rule, so the dialog follows a reload.
  const [editing, setEditing] = useState<string | "new">();
  const rows = rules.data ?? [];
  const edited = rows.find((r) => r.id === editing);
  const stale = toggle.error instanceof ApiProblem && toggle.error.status === 409;
  const typeOf = (rule: Rule) => types.data?.find((t) => t.code === rule.type);

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Rules</h1>
          <p className="text-text-2">Decide what raises an alert and how serious it is.</p>
        </div>
        <button
          type="button"
          className={button.primary}
          disabled={!types.data}
          onClick={() => setEditing("new")}
        >
          <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
          Create rule
        </button>
      </div>
      {rules.error && <ProblemNotice problem={rules.error} onRetry={() => void rules.refetch()} />}
      {types.error && <ProblemNotice problem={types.error} onRetry={() => void types.refetch()} />}
      {toggle.error && <ProblemNotice problem={toggle.error} />}
      {stale && (
        <button
          type="button"
          className={`${button.small} w-fit`}
          onClick={() => void rules.refetch().then((r) => !r.isError && toggle.reset())}
        >
          Reload the rules
        </button>
      )}
      <section className={cardClass}>
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
              {["Rule", "Severity", "Limit", "Status"].map((head) => (
                <th key={head} scope="col" className="h-10 px-4 font-medium first:px-5">
                  {head}
                </th>
              ))}
              <td />
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={r.id} className="border-b border-hairline last:border-0">
                <td className="px-5 py-3">
                  <span className="font-medium">{r.name}</span>
                  <p className="text-sm text-text-muted">{typeOf(r)?.description}</p>
                </td>
                <td className="px-4">
                  <SeverityBadge severity={r.severity} />
                </td>
                <td className="px-4 whitespace-nowrap">
                  <Limit rule={r} type={typeOf(r)} />
                </td>
                <td className="px-4">
                  <StatusBadge status={r.enabled ? "ENABLED" : "DISABLED"} />
                </td>
                <td className="px-4">
                  <div className="flex justify-end gap-2">
                    <button
                      type="button"
                      className={button.small}
                      aria-label={`${r.enabled ? "Disable" : "Enable"} ${r.name}`}
                      disabled={toggle.isPending}
                      onClick={() =>
                        toggle.mutate({
                          id: r.id,
                          body: {
                            name: r.name,
                            severity: r.severity,
                            params: r.params,
                            enabled: !r.enabled,
                            version: r.version,
                          },
                        })
                      }
                    >
                      {r.enabled ? "Disable" : "Enable"}
                    </button>
                    <button
                      type="button"
                      className={button.small}
                      aria-label={`Edit ${r.name}`}
                      // Without its schema the dialog would save the rule with no parameters.
                      disabled={!typeOf(r)}
                      onClick={() => setEditing(r.id)}
                    >
                      <Pencil className="size-4" strokeWidth={1.5} aria-hidden="true" />
                      Edit
                    </button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {rules.data && rows.length === 0 && <p className="px-5 py-6 text-text-2">No rules yet.</p>}
      </section>
      {types.data && (editing === "new" || edited) && (
        <RuleDialog
          rule={edited}
          types={types.data}
          reload={() => rules.refetch()}
          onClose={() => setEditing(undefined)}
        />
      )}
    </div>
  );
}

function Limit({ rule, type }: { rule: Rule; type?: RuleType }) {
  const limits = paramsOf(type).map((p) => ({ ...p, value: rule.params[p.key] ?? p.default }));
  if (!type) return null;
  if (limits.length === 0) return <span className="text-text-muted">None</span>;
  return limits.map((p) => (
    <div key={p.key}>
      {p.label}{" "}
      <span className="font-mono text-sm">
        {typeof p.value === "object" ? JSON.stringify(p.value) : String(p.value ?? "not set")}
        {p.unit && ` ${p.unit}`}
      </span>
    </div>
  ));
}
