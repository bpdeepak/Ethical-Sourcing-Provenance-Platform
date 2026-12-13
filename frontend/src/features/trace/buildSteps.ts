import type { components } from "@/api/provenance";

type Node = components["schemas"]["Node"];
type LineageGraph = components["schemas"]["LineageGraph"];

export type Step = {
  depth: number;
  kind: "CREATE" | "TRANSFORM";
  outputs: Node[];
  inputs: Node[];
  siteId: string | null;
  actor: string;
  at: string;
  /** 1-based numbers of other steps that use one of this step's shared inputs. */
  alsoUsedIn: number[];
};

const byId = (nodes: Node[]) => new Map(nodes.map((n) => [n.id, n]));
function groupBy<T>(items: T[], key: (item: T) => string) {
  const groups = new Map<string, T[]>();
  for (const item of items) groups.set(key(item), [...(groups.get(key(item)) ?? []), item]);
  return groups;
}
const unique = <T>(items: T[]) => [...new Set(items)];

function transformSteps(graph: LineageGraph): Step[] {
  const nodes = byId(graph.nodes);
  const events = groupBy(graph.edges, (e) => e.eventId);
  return [...events.values()].flatMap((edges) => {
    const pick = (ids: string[]) => unique(ids).flatMap((id) => nodes.get(id) ?? []);
    const outputs = pick(edges.map((e) => e.child));
    // An event whose outputs are not among the nodes cannot be placed, so it is left out.
    if (outputs.length === 0) return [];
    const first = edges[0]!;
    return {
      depth: Math.min(...outputs.map((n) => n.depth)),
      kind: "TRANSFORM" as const,
      outputs,
      inputs: pick(edges.map((e) => e.parent)),
      siteId: first.siteId ?? null,
      actor: outputs[0]?.originActorSupplierId ?? "",
      at: first.recordedAt,
      alsoUsedIn: [],
    };
  });
}

function createSteps(graph: LineageGraph): Step[] {
  const created = graph.nodes.filter((n) => n.originType === "CREATE");
  const groups = groupBy(
    created,
    (n) => `${n.originActorSupplierId}|${n.originSiteId ?? ""}|${n.originAt}`,
  );
  return [...groups.values()].map((outputs) => {
    const first = outputs[0]!;
    return {
      depth: Math.min(...outputs.map((n) => n.depth)),
      kind: "CREATE" as const,
      outputs,
      inputs: [],
      siteId: first.originSiteId ?? null,
      actor: first.originActorSupplierId,
      at: first.originAt,
      alsoUsedIn: [],
    };
  });
}

/** One step per ledger event, nearest the asset first; a shared input is listed in its first step only. */
export function buildSteps(graph: LineageGraph): Step[] {
  const steps = [...transformSteps(graph), ...createSteps(graph)].sort(
    (a, b) => a.depth - b.depth || a.at.localeCompare(b.at),
  );
  const firstUse = new Map<string, number>();
  steps.forEach((step, i) => {
    step.inputs = step.inputs.filter((input) => {
      const earlier = firstUse.get(input.id);
      if (earlier === undefined) {
        firstUse.set(input.id, i);
        return true;
      }
      link(steps[earlier]!, i + 1);
      link(step, earlier + 1);
      return false;
    });
  });
  return steps;
}

function link(step: Step, other: number) {
  if (!step.alsoUsedIn.includes(other))
    step.alsoUsedIn = [...step.alsoUsedIn, other].sort((a, b) => a - b);
}
