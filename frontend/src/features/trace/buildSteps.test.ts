import { describe, expect, it } from "vitest";
import { edge, node, uuid, type LineageGraph } from "@/test/fixtures";
import { buildSteps } from "./buildSteps";

const graph = (nodes: LineageGraph["nodes"], edges: LineageGraph["edges"]): LineageGraph => ({
  root: nodes[0]!.id,
  nodes,
  edges,
});

describe("buildSteps", () => {
  it("groupsEdgesByEvent", () => {
    // Event 50 turns inputs 2 and 3 into outputs 1 and 4; they form one step, not four.
    const g = graph(
      [
        node(1, { depth: 0, originType: "TRANSFORM" }),
        node(4, { depth: 0, originType: "TRANSFORM" }),
        node(2, { depth: 1 }),
        node(3, { depth: 1 }),
      ],
      [edge(2, 1, 50), edge(3, 1, 50), edge(2, 4, 50), edge(3, 4, 50)],
    );
    const transforms = buildSteps(g).filter((s) => s.kind === "TRANSFORM");
    expect(transforms).toHaveLength(1);
    expect(transforms[0]!.inputs.map((n) => n.id).sort()).toEqual([uuid(2), uuid(3)]);
    expect(transforms[0]!.outputs.map((n) => n.id).sort()).toEqual([uuid(1), uuid(4)]);
    expect(transforms[0]!.depth).toBe(0);
  });

  it("diamondInputRendersOnce", () => {
    // Input 3 feeds two events; it is listed in the first step only and both steps point at each other.
    const g = graph(
      [
        node(1, { depth: 0, originType: "TRANSFORM" }),
        node(2, { depth: 0, originType: "TRANSFORM" }),
        node(3, { depth: 1 }),
      ],
      [
        edge(3, 1, 50, { recordedAt: "2026-12-09T10:00:00Z" }),
        edge(3, 2, 51, { recordedAt: "2026-12-09T11:00:00Z" }),
      ],
    );
    const all = buildSteps(g);
    const transforms = all.filter((s) => s.kind === "TRANSFORM");
    expect(transforms).toHaveLength(2);
    const listed = transforms.flatMap((s) => s.inputs).filter((n) => n.id === uuid(3));
    expect(listed).toHaveLength(1);
    const numberOf = (s: (typeof all)[number]) => all.indexOf(s) + 1;
    expect(transforms[0]!.alsoUsedIn).toEqual([numberOf(transforms[1]!)]);
    expect(transforms[1]!.alsoUsedIn).toEqual([numberOf(transforms[0]!)]);
  });

  it("createStepHasNoInputs", () => {
    const g = graph([node(1, { depth: 0 }), node(2, { depth: 0 })], []);
    const steps = buildSteps(g);
    expect(steps).toHaveLength(1);
    expect(steps[0]).toMatchObject({
      kind: "CREATE",
      inputs: [],
      siteId: uuid(900),
      actor: "SUP-1",
    });
    expect(steps[0]!.outputs).toHaveLength(2);
  });

  it("skipsAnEventWhoseOutputsAreMissingFromTheNodes", () => {
    const g = graph([node(1, { depth: 0 }), node(2, { depth: 1 })], [edge(2, 99, 50)]);
    expect(() => buildSteps(g)).not.toThrow();
    expect(buildSteps(g).every((s) => Number.isFinite(s.depth))).toBe(true);
  });
});
