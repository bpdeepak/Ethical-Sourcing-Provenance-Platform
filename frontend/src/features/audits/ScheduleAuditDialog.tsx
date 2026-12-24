import { useState, type FormEvent } from "react";
import { useDirectory } from "@/features/directory/useDirectory";
import { button, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { useAuditors, useScheduleAudit } from "./queries";

const STANDARD = /^[A-Z][A-Z0-9_]{1,31}$/;
const SCOPE_MAX = 500;
const EMPTY = { supplier: "", site: "", standard: "", scope: "", auditor: "", due: "" };

type Props = { supplierId?: string; onClose: () => void };

export function ScheduleAuditDialog({ supplierId, onClose }: Props) {
  const directory = useDirectory();
  const auditors = useAuditors(true);
  const schedule = useScheduleAudit();
  const [form, setForm] = useState(EMPTY);
  const [errors, setErrors] = useState<Partial<typeof EMPTY>>({});
  const supplier = supplierId ?? form.supplier;
  const sites = directory.entries.find((s) => s.id === supplier)?.sites ?? [];
  const set = (patch: Partial<typeof EMPTY>) => setForm((f) => ({ ...f, ...patch }));

  function submit(e: FormEvent) {
    e.preventDefault();
    const standard = form.standard.trim().toUpperCase();
    const scope = form.scope.trim();
    const next = {
      supplier: supplier ? undefined : "Choose a supplier.",
      standard: STANDARD.test(standard)
        ? undefined
        : "Use 2 to 32 letters, digits or underscores, starting with a letter.",
      scope: scope ? undefined : "Say what the audit covers.",
      auditor: form.auditor ? undefined : "Choose an auditor.",
      due: form.due ? undefined : "Choose a due date.",
    };
    setErrors(next);
    if (Object.values(next).some(Boolean)) return;
    schedule.mutate(
      {
        supplierId: supplier,
        siteId: form.site || undefined,
        standard,
        scope,
        auditorId: form.auditor,
        dueDate: form.due,
      },
      { onSuccess: onClose },
    );
  }

  const name = supplierId && (directory.supplierName(supplierId) ?? supplierId);

  return (
    <Dialog
      open
      onClose={onClose}
      title="Schedule audit"
      description={
        name ? `An audit of ${name}.` : "Choose who is audited, against what, and by whom."
      }
    >
      <form noValidate onSubmit={submit} className="flex flex-col gap-4">
        {directory.failed && (
          <p role="status" className="text-sm text-text-muted">
            Suppliers and sites could not be loaded.
          </p>
        )}
        {!supplierId && (
          <Field label="Supplier" error={errors.supplier}>
            {(props) => (
              <select
                {...props}
                value={form.supplier}
                onChange={(e) => set({ supplier: e.target.value, site: "" })}
                className={inputClass}
              >
                <option value="">Choose a supplier</option>
                {directory.entries.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name}
                  </option>
                ))}
              </select>
            )}
          </Field>
        )}
        <Field label="Site (optional)">
          {(props) => (
            <select
              {...props}
              value={form.site}
              onChange={(e) => set({ site: e.target.value })}
              className={inputClass}
            >
              <option value="">No particular site</option>
              {sites.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field label="Standard" error={errors.standard} hint="For example SA8000, GOTS or LABOUR.">
          {(props) => (
            <input
              {...props}
              maxLength={32}
              value={form.standard}
              onChange={(e) => set({ standard: e.target.value })}
              className={inputClass}
            />
          )}
        </Field>
        <Field label="Scope" error={errors.scope}>
          {(props) => (
            <textarea
              {...props}
              rows={3}
              maxLength={SCOPE_MAX}
              value={form.scope}
              onChange={(e) => set({ scope: e.target.value })}
              className={`${inputClass} h-auto py-2`}
            />
          )}
        </Field>
        <Field label="Auditor" error={errors.auditor}>
          {(props) => (
            <select
              {...props}
              value={form.auditor}
              onChange={(e) => set({ auditor: e.target.value })}
              className={inputClass}
            >
              <option value="">Choose an auditor</option>
              {auditors.data?.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.displayName}
                </option>
              ))}
            </select>
          )}
        </Field>
        {auditors.error && (
          <ProblemNotice problem={auditors.error} onRetry={() => void auditors.refetch()} />
        )}
        {auditors.data?.length === 0 && (
          <div role="status" className="flex items-center justify-between gap-4 text-sm">
            <p>There are no auditors to assign.</p>
            <button type="button" className={button.small} onClick={() => void auditors.refetch()}>
              Retry
            </button>
          </div>
        )}
        <Field label="Due date" error={errors.due}>
          {(props) => (
            <input
              {...props}
              type="date"
              value={form.due}
              onChange={(e) => set({ due: e.target.value })}
              className={inputClass}
            />
          )}
        </Field>
        {schedule.error && <ProblemNotice problem={schedule.error} />}
        <div className="flex justify-end gap-2">
          <button type="button" className={button.secondary} onClick={onClose}>
            Cancel
          </button>
          <button type="submit" className={button.primary} disabled={schedule.isPending}>
            Schedule
          </button>
        </div>
      </form>
    </Dialog>
  );
}
