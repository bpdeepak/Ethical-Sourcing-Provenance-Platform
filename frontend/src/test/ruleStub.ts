import { http, HttpResponse } from "msw";
import type { components } from "@/api/compliance";
import { rule, ruleTypes } from "./complianceFixtures";
import { uuid } from "./fixtures";
import { server } from "./setup";

type Rule = components["schemas"]["RuleResponse"];

const types: components["schemas"]["RuleTypeResponse"][] = [
  ...ruleTypes,
  {
    code: "SUPPLIER_BANNED",
    description: "A supplier is banned",
    trigger: "SupplierBanned",
    affectsTrust: false,
    paramsSchema: { type: "object", additionalProperties: false, properties: {} },
  },
];

export const conflict = () =>
  HttpResponse.json({ title: "Rule changed", status: 409 }, { status: 409 });

/** A write that stays in flight until released. */
export function hold() {
  let release = () => {};
  const released = new Promise<void>((resolve) => (release = resolve));
  return { release: () => release(), write: () => released.then(() => undefined) };
}

/** Serves `state.rules`; writes are recorded and answered by `write`. */
export function stubRules(
  initial: Partial<Rule>[] = [{}],
  {
    write,
    served = types,
  }: {
    write?: () => Response | undefined | Promise<Response | undefined>;
    served?: typeof types;
  } = {},
) {
  const state = {
    rules: initial.map((over, i) => rule({ id: uuid(20 + i), ...over })),
    writes: [] as { method: string; path: string; body: unknown }[],
  };
  const save = async ({ request }: { request: Request }) => {
    const body = (await request.json()) as Partial<Rule>;
    const path = new URL(request.url).pathname;
    state.writes.push({ method: request.method, path, body });
    const refused = await write?.();
    if (refused) return refused;
    const id = request.method === "POST" ? uuid(99) : path.split("/").pop()!;
    const old = state.rules.find((r) => r.id === id);
    const saved = rule({ ...old, ...body, id, version: (old?.version ?? -1) + 1 });
    state.rules = [...state.rules.filter((r) => r.id !== id), saved];
    return HttpResponse.json(saved);
  };
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/compliance/rule-types", () => HttpResponse.json(served)),
    http.get("*/api/compliance/rules", () => HttpResponse.json(state.rules)),
    http.post("*/api/compliance/rules", save),
    http.put("*/api/compliance/rules/:id", save),
  );
  return state;
}
