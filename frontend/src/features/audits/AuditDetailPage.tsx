import { Link } from "@tanstack/react-router";
import { Play, X } from "lucide-react";
import { useState, type FormEvent, type ReactNode } from "react";
import { ApiProblem } from "@/api/problem";
import { useSession } from "@/auth/useSession";
import { ActionHistory } from "@/features/actions/ActionHistory";
import { useDirectory } from "@/features/directory/useDirectory";
import { REASON_MAX, reasonError } from "@/features/suppliers/model";
import { button, cardClass, inputClass } from "@/ui/controls";
import { Dialog } from "@/ui/Dialog";
import { Field } from "@/ui/Field";
import { formatDate, materialLabel, shortId } from "@/ui/format";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import { CloseAudit, type CloseDraft } from "./CloseAudit";
import { FindingForm, Findings } from "./Findings";
import {
  auditTitle,
  EMPTY_FINDING,
  standardName,
  useAudit,
  useAuditors,
  useAuditWrite,
  type Audit,
  type AuditWrite,
} from "./queries";

export function AuditDetailPage({ auditId }: { auditId: string }) {
  const { user } = useSession();
  const officer = user.roles.includes("officer");
  const staff = officer || user.roles.includes("auditor");
  const { data: audit, error, refetch } = useAudit(auditId);
  const write = useAuditWrite(auditId);
  // Held here, not in the forms, so a status change never throws away what was typed.
  const [finding, setFinding] = useState(EMPTY_FINDING);
  const [closing, setClosing] = useState<CloseDraft>({ summary: "" });
  const [reason, setReason] = useState("");
  const [before, setBefore] = useState<Audit["status"]>();
  const notice = error && <ProblemNotice problem={error} onRetry={() => void refetch()} />;
  if (!audit) return notice || <p className="text-text-muted">Loading audit…</p>;

  const mine = user.roles.includes("auditor") && audit.auditorId === user.id;
  const working = mine && audit.status === "IN_PROGRESS";
  const cancellable = officer && (audit.status === "SCHEDULED" || audit.status === "IN_PROGRESS");
  const busy = write.isPending;
  const conflict = write.error instanceof ApiProblem && write.error.status === 409;
  // The cancel dialog covers the page's conflict notice, so it shows its own.
  const problemFor = (kind: AuditWrite["kind"]) =>
    write.error && write.variables.kind === kind && (!conflict || kind === "cancel") ? (
      <ProblemNotice problem={write.error} />
    ) : null;
  const send: typeof write.mutate = (next, options) => {
    setBefore(audit.status);
    write.mutate(next, options);
  };
  const unsaved = [
    ...(working ? [] : [finding.description, finding.evidence, closing.summary]),
    ...(cancellable ? [] : [reason]),
  ].filter((t) => t.trim());
  const ownEnd =
    write.isSuccess && (write.variables.kind === "close" || write.variables.kind === "cancel");
  // Typed text with nowhere to go means someone else ended the work, seen by refetch or 409.
  const moved = !busy && !error && !ownEnd && (conflict || unsaved.length > 0);

  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">{auditTitle(audit)}</h1>
        <div className="mt-1 flex flex-wrap items-center gap-4 text-text-2">
          <StatusBadge status={audit.status} />
          {audit.outcome && <StatusBadge status={audit.outcome} />}
          {staff ? (
            <Link
              to="/suppliers/$supplierId"
              params={{ supplierId: audit.supplierId }}
              className="font-mono text-sm text-accent-ink hover:underline"
            >
              {audit.supplierId}
            </Link>
          ) : (
            <span className="font-mono text-sm">{audit.supplierId}</span>
          )}
          <span>Due {formatDate(audit.dueDate)}</span>
        </div>
      </div>
      {notice}
      {conflict && <ProblemNotice problem={write.error} />}
      {moved && (
        <p role="status">
          This audit changed while you were working.
          {(!conflict || audit.status !== before) &&
            ` It is now ${materialLabel(audit.status).toLowerCase()}.`}
        </p>
      )}
      {problemFor("start")}
      {problemFor("remove")}
      <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_344px]">
        <div className="flex flex-col gap-6">
          {(audit.status === "CLOSED" || audit.status === "CANCELLED") && audit.summary && (
            <Text title={audit.status === "CLOSED" ? "Summary" : "Why it was cancelled"}>
              {audit.summary}
            </Text>
          )}
          {(audit.findings || audit.status !== "CANCELLED") && (
            <Findings
              findings={audit.findings}
              busy={busy}
              onRemove={working ? (findingId) => send({ kind: "remove", findingId }) : undefined}
            />
          )}
          {working && (
            <FindingForm
              count={audit.findings?.length ?? 0}
              draft={finding}
              onChange={setFinding}
              busy={busy}
              problem={problemFor("add")}
              onAdd={(next) =>
                send({ kind: "add", finding: next }, { onSuccess: () => setFinding(EMPTY_FINDING) })
              }
            />
          )}
          {!busy && unsaved.length > 0 && <Text title="Not saved">{unsaved.join("\n")}</Text>}
        </div>
        <div className="flex flex-col gap-6">
          <Details audit={audit} mine={mine} />
          {mine && audit.status === "SCHEDULED" && (
            <button
              type="button"
              className={`${button.primary} w-fit`}
              disabled={busy}
              onClick={() => send({ kind: "start" })}
            >
              <Play className="size-4" strokeWidth={1.5} aria-hidden="true" />
              Start audit
            </button>
          )}
          {working && (
            <CloseAudit
              critical={audit.findings?.some((f) => f.severity === "CRITICAL") ?? false}
              draft={closing}
              onChange={setClosing}
              busy={busy}
              problem={problemFor("close")}
              onConfirm={(outcome, summary) =>
                send(
                  { kind: "close", outcome, summary },
                  { onSuccess: () => setClosing({ summary: "" }) },
                )
              }
            />
          )}
          {cancellable && (
            <CancelAudit
              busy={busy}
              problem={problemFor("cancel")}
              reason={reason}
              onReason={setReason}
              onOpen={() => {
                if (!busy) write.reset();
              }}
              onCancel={(trimmed) =>
                send({ kind: "cancel", reason: trimmed }, { onSuccess: () => setReason("") })
              }
            />
          )}
          <ActionHistory subjectType="AUDIT" subjectId={audit.id} />
        </div>
      </div>
    </div>
  );
}

function Text({ title, children }: { title: string; children: string }) {
  return (
    <section className={`${cardClass} flex flex-col gap-2 p-5`} aria-label={title}>
      <h2 className="font-medium">{title}</h2>
      <p className="whitespace-pre-wrap">{children}</p>
    </section>
  );
}

function Details({ audit, mine }: { audit: Audit; mine: boolean }) {
  const { user } = useSession();
  const officer = user.roles.includes("officer");
  // A failed or partial list only costs the name, so the short id stands in.
  const auditors = useAuditors(officer);
  const { siteName } = useDirectory();
  const auditor = mine
    ? `You, ${user.name}`
    : (auditors.data?.find((a) => a.id === audit.auditorId)?.displayName ??
      shortId(audit.auditorId));
  const rows: [string, ReactNode][] = [
    ["Standard", standardName(audit.standard)],
    ["Scope", audit.scope],
    ["Site", audit.siteId ? (siteName(audit.siteId) ?? shortId(audit.siteId)) : "Not set"],
    ["Due", formatDate(audit.dueDate)],
  ];
  if (officer || user.roles.includes("auditor")) rows.push(["Auditor", auditor]);

  return (
    <section className={`${cardClass} flex flex-col gap-3 p-5`} aria-labelledby="details">
      <h2 id="details" className="font-medium">
        Details
      </h2>
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-2">
        {rows.map(([term, value]) => (
          <div key={term} className="contents">
            <dt className="text-text-muted">{term}</dt>
            <dd className="break-words whitespace-pre-wrap">{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

type CancelProps = {
  busy: boolean;
  problem: ReactNode;
  reason: string;
  onReason: (reason: string) => void;
  onOpen: () => void;
  onCancel: (reason: string) => void;
};

/** Unmounts, closing the dialog, once the audit can no longer be cancelled. */
function CancelAudit({ busy, problem, reason, onReason, onOpen, onCancel }: CancelProps) {
  const [open, setOpen] = useState(false);
  const [error, setError] = useState<string>();

  function submit(e: FormEvent) {
    e.preventDefault();
    const invalid = reasonError(reason);
    setError(invalid);
    if (!invalid) onCancel(reason.trim());
  }

  return (
    <>
      <button
        type="button"
        className={`${button.danger} w-fit`}
        onClick={() => {
          setError(undefined);
          onOpen();
          setOpen(true);
        }}
      >
        <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
        Cancel audit
      </button>
      <Dialog
        open={open}
        onClose={() => setOpen(false)}
        title="Cancel this audit?"
        description="It cannot be reopened. The supplier sees the reason."
      >
        <form noValidate onSubmit={submit} className="flex flex-col gap-4">
          <Field label="Reason" error={error}>
            {(props) => (
              <textarea
                {...props}
                rows={3}
                maxLength={REASON_MAX}
                value={reason}
                onChange={(e) => onReason(e.target.value)}
                className={`${inputClass} h-auto py-2`}
              />
            )}
          </Field>
          {problem}
          <div className="flex justify-end gap-2">
            <button type="button" className={button.secondary} onClick={() => setOpen(false)}>
              Keep audit
            </button>
            <button type="submit" className={button.danger} disabled={busy}>
              Cancel audit
            </button>
          </div>
        </form>
      </Dialog>
    </>
  );
}
