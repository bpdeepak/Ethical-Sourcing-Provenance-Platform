import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { button } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { useRefreshSupplier } from "./queries";
import { ReasonDialog } from "./ReasonDialog";
import { allowedTransitions, needsReason, type SupplierStatus, type Transition } from "./model";

const COPY: Record<Transition, { label: string; title: string; description: string; cls: string }> =
  {
    approve: { label: "Approve", title: "Approve supplier", description: "", cls: button.primary },
    reject: {
      label: "Reject",
      title: "Reject supplier",
      description: "The supplier cannot take part. This cannot be undone.",
      cls: button.danger,
    },
    ban: {
      label: "Ban supplier",
      title: "Ban supplier",
      description: "The supplier is blocked from recording or receiving assets until reinstated.",
      cls: button.danger,
    },
    reinstate: {
      label: "Reinstate",
      title: "Reinstate supplier",
      description: "The supplier returns to approved.",
      cls: button.secondary,
    },
  };

type Props = { supplierId: string; status: SupplierStatus };

export function LifecycleActions({ supplierId, status }: Props) {
  const refresh = useRefreshSupplier(supplierId);
  const [asking, setAsking] = useState<Transition>();

  const run = useMutation({
    mutationFn: async ({ action, reason }: { action: Transition; reason?: string }) => {
      const path = { id: supplierId };
      if (action === "approve") {
        await supplierApi.POST("/api/suppliers/{id}/approve", { params: { path } });
      } else {
        const endpoint = {
          reject: "/api/suppliers/{id}/reject",
          ban: "/api/suppliers/{id}/ban",
          reinstate: "/api/suppliers/{id}/reinstate",
        } as const;
        await supplierApi.POST(endpoint[action], {
          params: { path },
          body: { reason: reason ?? "" },
        });
      }
    },
    // A lost race (409) is answered by showing the current state, so refetch either way.
    onSettled: () => {
      setAsking(undefined);
      return refresh();
    },
  });

  const actions = allowedTransitions(status);
  if (actions.length === 0 && !run.error) return null;

  function start(action: Transition) {
    run.reset();
    if (needsReason(action)) setAsking(action);
    else run.mutate({ action });
  }

  return (
    <div className="flex flex-col items-end gap-3">
      <div className="flex gap-2">
        {actions.map((a) => (
          <button
            key={a}
            type="button"
            className={COPY[a].cls}
            disabled={run.isPending}
            onClick={() => start(a)}
          >
            {COPY[a].label}
          </button>
        ))}
      </div>
      {run.error && (
        <div className="w-full max-w-sm text-left">
          <ProblemNotice problem={run.error} />
        </div>
      )}
      {asking && (
        <ReasonDialog
          open
          title={COPY[asking].title}
          description={COPY[asking].description}
          pending={run.isPending}
          onSubmit={(reason) => run.mutate({ action: asking, reason })}
          onClose={() => setAsking(undefined)}
        />
      )}
    </div>
  );
}
