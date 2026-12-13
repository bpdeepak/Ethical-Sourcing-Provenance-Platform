import { button } from "@/ui/controls";

type Props = {
  requestId: string;
  pending: boolean;
  submitLabel: string;
  onCancel: () => void;
};

export function WriteFooter({ requestId, pending, submitLabel, onCancel }: Props) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4">
      <p className="flex min-w-0 flex-col gap-1 text-xs text-text-muted">
        <span>Safe to retry: a repeat submit replays this record</span>
        <code className="font-mono [overflow-wrap:anywhere]">{requestId}</code>
      </p>
      <div className="flex gap-2">
        <button type="button" className={button.secondary} onClick={onCancel}>
          Cancel
        </button>
        <button type="submit" className={button.primary} disabled={pending}>
          {pending ? "Saving…" : submitLabel}
        </button>
      </div>
    </div>
  );
}
