import { Link } from "@tanstack/react-router";
import { cn } from "@/lib/utils";
import { cardClass, inputClass } from "@/ui/controls";
import { FilterChip } from "@/ui/FilterChip";
import { formatWhen, materialLabel, shortId } from "@/ui/format";
import { ListPager } from "@/ui/ListPager";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { ACTIONS, actionLabel, actorLabel } from "./actionLabel";
import { ACTION_PAGE_SIZE, useActions, type ActionFilters } from "./queries";

const SUBJECT_TYPES = ["SUPPLIER", "CERTIFICATE", "ALERT", "AUDIT", "RULE"];

type Props = { filters: ActionFilters; onChange: (patch: Partial<ActionFilters>) => void };

/** Officer view of everything anyone did. */
export function ActionsPage({ filters, onChange }: Props) {
  const { action, subjectType, actorId, page } = filters;
  const { data, error, refetch } = useActions(filters);
  const rows = data?.content ?? [];
  // A filter can leave no rows to take the name from; the id stands in.
  const actorName = rows.find((a) => a.actorId === actorId)?.actorName;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Action log</h1>
        <p className="mt-1 text-text-2">Who did what, newest first.</p>
      </div>
      <section className={cardClass}>
        <div className="flex flex-wrap items-center gap-4 px-5 py-4">
          <CodeSelect
            label="Action"
            all="All actions"
            options={ACTIONS}
            name={actionLabel}
            value={action}
            onChange={(next) => onChange({ action: next, page: 0 })}
          />
          <CodeSelect
            label="Subject type"
            all="All subjects"
            options={SUBJECT_TYPES}
            name={materialLabel}
            value={subjectType}
            onChange={(next) => onChange({ subjectType: next, page: 0 })}
          />
          {actorId && (
            <div className="ml-auto">
              <FilterChip
                prefix="Actions by"
                name={actorLabel(actorId, actorName)}
                clearLabel="Clear person filter"
                onClear={() => onChange({ actorId: undefined, page: 0 })}
              />
            </div>
          )}
        </div>
        {error && (
          <div className="px-5 pb-4">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-hairline-strong text-left text-sm text-text-muted">
              {["Time", "Name", "Role", "Action", "Subject"].map((head) => (
                <th key={head} scope="col" className="h-10 px-4 font-medium first:px-5 last:px-5">
                  {head}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((a) => (
              <tr
                key={a.eventId}
                className="border-b border-hairline last:border-0 hover:bg-text/[0.04]"
              >
                <td className="h-13 px-5 py-2 whitespace-nowrap text-text-2">
                  <time dateTime={a.occurredAt}>{formatWhen(a.occurredAt)}</time>
                </td>
                <td className="px-4">
                  <button
                    type="button"
                    className="font-medium hover:text-accent-ink"
                    aria-label={`Filter by ${actorLabel(a.actorId, a.actorName)}`}
                    onClick={() => onChange({ actorId: a.actorId, page: 0 })}
                  >
                    {actorLabel(a.actorId, a.actorName)}
                  </button>
                </td>
                <td className="px-4 text-text-2">{a.actorRoles.map(materialLabel).join(", ")}</td>
                <td className="px-4">{actionLabel(a.action)}</td>
                <td className="px-5">
                  <Subject type={a.subjectType} id={a.subjectId} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {data?.page.totalElements === 0 && (
          <p className="px-5 py-6 text-text-2">No actions match these filters.</p>
        )}
        <ListPager
          page={page}
          size={ACTION_PAGE_SIZE}
          total={data?.page.totalElements}
          onPage={(next) => onChange({ page: next })}
        />
      </section>
    </div>
  );
}

type SelectProps = {
  label: string;
  all: string;
  options: string[];
  name: (code: string) => string;
  value: string | undefined;
  onChange: (value: string | undefined) => void;
};

function CodeSelect({ label, all, options, name, value, onChange }: SelectProps) {
  // A code from the URL that this build does not list stays selected.
  const codes = value && !options.includes(value) ? [value, ...options] : options;
  return (
    <select
      aria-label={label}
      value={value ?? ""}
      onChange={(e) => onChange(e.target.value || undefined)}
      className={cn(inputClass, "w-56")}
    >
      <option value="">{all}</option>
      {codes.map((code) => (
        <option key={code} value={code}>
          {name(code)}
        </option>
      ))}
    </select>
  );
}

function Subject({ type, id }: { type: string; id: string }) {
  const text = `${materialLabel(type)} ${type === "SUPPLIER" ? id : shortId(id)}`;
  const linkClass = "text-accent-ink hover:underline hover:underline-offset-4";
  switch (type) {
    case "SUPPLIER":
      return (
        <Link to="/suppliers/$supplierId" params={{ supplierId: id }} className={linkClass}>
          {text}
        </Link>
      );
    case "ALERT":
      return (
        <Link to="/alerts/$alertId" params={{ alertId: id }} className={linkClass}>
          {text}
        </Link>
      );
    case "AUDIT":
      return (
        <Link to="/audits/$auditId" params={{ auditId: id }} className={linkClass}>
          {text}
        </Link>
      );
    default:
      return <span className="text-text-2">{text}</span>;
  }
}
