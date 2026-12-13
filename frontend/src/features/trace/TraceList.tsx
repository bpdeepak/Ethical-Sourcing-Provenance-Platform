import { MapPin } from "lucide-react";
import type { ReactNode } from "react";
import type { components } from "@/api/provenance";
import { DirectoryNotice } from "@/features/directory/DirectoryNotice";
import { useDirectory } from "@/features/directory/useDirectory";
import { NotVisible } from "@/ui/NotVisible";
import { formatWhen } from "@/ui/format";
import { buildSteps, type Step } from "./buildSteps";
import { MergeCard } from "./MergeCard";

type LineageGraph = components["schemas"]["LineageGraph"];
type Node = components["schemas"]["Node"];

const mono = (id: string) => <code className="font-mono text-sm">{id}</code>;

function stepLabel(step: Step, index: number, direction: "back" | "forward") {
  if (step.kind === "CREATE") return "Where it started";
  if (direction === "forward") return index === 0 ? "Used next" : "Then used";
  return index === 0 ? "Last step" : "Earlier step";
}

export function TraceList({
  graph,
  direction,
}: {
  graph: LineageGraph;
  direction: "back" | "forward";
}) {
  const steps = buildSteps(graph);
  const ids = graph.nodes
    .flatMap((n) => [n.originActorSupplierId, n.holderSupplierId ?? ""])
    .filter(Boolean);
  const { supplierName, siteName, failed } = useDirectory(ids);

  const supplier = (id: string) => supplierName(id) ?? mono(id);
  const site = (id: string | null): ReactNode =>
    id === null ? <NotVisible /> : (siteName(id) ?? mono(id.slice(0, 8)));
  const holderNote = (n: Node): ReactNode =>
    n.holderSupplierId === null ? (
      <span>
        Holder of the {n.quantity} {n.unit} {n.material.toLowerCase()}: <NotVisible />
      </span>
    ) : (
      <span>Held by {supplier(n.holderSupplierId!)}</span>
    );

  return (
    <>
      <DirectoryNotice failed={failed} />
      <ol aria-label="Trace" className="flex flex-col">
        {steps.map((step, i) => {
          const n = i + 1;
          const alsoUsed = step.alsoUsedIn.map((s) => (
            <a key={s} href={`#trace-step-${s}`} className="underline underline-offset-2">
              Also used in step {s}
            </a>
          ));
          return (
            <li
              key={n}
              id={`trace-step-${n}`}
              className="group grid grid-cols-[32px_minmax(0,1fr)] gap-4"
            >
              <div className="flex flex-col items-center">
                <span className="mt-2 grid size-6 place-items-center rounded-full bg-surface-raised font-mono text-xs text-text-2 shadow-[inset_0_0_0_1px_var(--hairline-strong)]">
                  {n}
                </span>
                <span className="my-1 w-px flex-1 bg-hairline-strong group-last:hidden" />
              </div>
              <div className="min-w-0 pb-6 group-last:pb-0">
                <div className="flex h-10 items-center gap-2 text-sm text-text-muted">
                  <MapPin className="size-4" strokeWidth={1.5} aria-hidden="true" />
                  <span>{stepLabel(step, i, direction)}</span>
                </div>
                <MergeCard
                  inputs={step.inputs}
                  outputs={step.outputs}
                  siteLabel={site(step.siteId)}
                  supplierLabel={supplier(step.actor)}
                  whenLabel={`${step.kind === "CREATE" ? "Created" : "Transformed"} ${formatWhen(step.at)}`}
                  inputsNote={
                    step.kind === "TRANSFORM" && step.inputs.length === 0 ? alsoUsed : undefined
                  }
                  notes={[
                    ...step.outputs.filter((o) => o.status !== "CONSUMED").map(holderNote),
                    ...(step.inputs.length > 0 && alsoUsed.length > 0 ? [alsoUsed] : []),
                  ]}
                />
              </div>
            </li>
          );
        })}
      </ol>
    </>
  );
}
