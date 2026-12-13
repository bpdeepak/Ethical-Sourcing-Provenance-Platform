import { useState } from "react";
import { ApiProblem } from "@/api/problem";
import { TraceList } from "@/features/trace/TraceList";
import { cn } from "@/lib/utils";
import { cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { useTrace } from "./queries";

type Direction = "back" | "forward";

const tabs: { id: Direction; label: string }[] = [
  { id: "back", label: "Trace back" },
  { id: "forward", label: "Trace forward" },
];

/** Forward is the impact view and the API allows it for officers only, so others never see the tab. */
export function TracePanel({ assetId, canForward }: { assetId: string; canForward: boolean }) {
  const [direction, setDirection] = useState<Direction>("back");
  const visible = canForward ? tabs : tabs.slice(0, 1);
  return (
    <section className="flex flex-col gap-4">
      <div
        role="tablist"
        aria-label="Trace direction"
        className="flex gap-1 border-b border-hairline"
      >
        {visible.map((t) => (
          <button
            key={t.id}
            type="button"
            role="tab"
            id={`tab-${t.id}`}
            aria-selected={direction === t.id}
            aria-controls="trace-panel"
            onClick={() => setDirection(t.id)}
            className={cn(
              "-mb-px h-10 border-b-2 border-transparent px-3 text-text-2 hover:text-text",
              direction === t.id && "border-accent text-text",
            )}
          >
            {t.label}
          </button>
        ))}
      </div>
      <div id="trace-panel" role="tabpanel" aria-labelledby={`tab-${direction}`}>
        <TraceBody assetId={assetId} direction={direction} />
      </div>
    </section>
  );
}

function TraceBody({ assetId, direction }: { assetId: string; direction: Direction }) {
  const { data, error, refetch } = useTrace(assetId, direction);
  if (error) return <TraceProblem error={error} onRetry={() => void refetch()} />;
  if (!data) return <p className="text-text-2">Loading trace</p>;
  return <TraceList graph={data} direction={direction} />;
}

function TraceProblem({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  if (error instanceof ApiProblem && error.type.endsWith("/graph-too-large")) {
    return (
      <div role="alert" className={`${cardClass} flex flex-col gap-2 p-5`}>
        <h2 className="text-md font-medium">This trace is too large to show</h2>
        <p className="text-text-2">{error.detail}.</p>
        <p className="text-text-2">
          Showing only part of it would hide steps, so no list is shown. Open a nearer asset and
          trace from there.
        </p>
      </div>
    );
  }
  return <ProblemNotice problem={error} onRetry={onRetry} />;
}
