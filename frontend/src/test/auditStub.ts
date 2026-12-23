import { focusManager } from "@tanstack/react-query";
import { act } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { audit } from "./complianceFixtures";
import { uuid } from "./fixtures";
import { server } from "./setup";

type Audit = ReturnType<typeof audit>;

export const finding = (over: Partial<NonNullable<Audit["findings"]>[number]> = {}) => ({
  id: uuid(7),
  category: "HEALTH_SAFETY" as const,
  severity: "CRITICAL" as const,
  description: "The fire exit was locked.",
  evidence: "Photo 14",
  recordedAt: "2026-12-22T10:42:00Z",
  ...over,
});

export const directory = [
  {
    id: "SUP-002",
    name: "Kaveri Mills",
    sites: [{ id: uuid(8), name: "Kaveri Spinning Mill" }],
  },
  { id: "SUP-003", name: "Deccan Cotton", sites: [{ id: uuid(9), name: "Deccan Farm" }] },
];

/** Serves `state.audit`; writes are recorded and answered by `write`, else applied. */
export function auditStub(initial: Partial<Audit> = {}, write?: () => Response | undefined) {
  const state = { audit: audit(initial), writes: [] as { op: string; body?: unknown }[] };
  const url = `*/api/compliance/audits/${uuid(3)}`;
  const apply = (op: string, body: unknown, patch: () => Partial<Audit>) => {
    state.writes.push(body === undefined ? { op } : { op, body });
    const refused = write?.();
    if (refused) return refused;
    state.audit = { ...state.audit, ...patch() };
    return HttpResponse.json(state.audit);
  };
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json(directory)),
    http.get("*/api/actions", () =>
      HttpResponse.json({
        content: [],
        page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      }),
    ),
    http.get("*/api/compliance/auditors", () =>
      HttpResponse.json([{ id: "u-9", username: "vik", displayName: "Vikram Iyer" }]),
    ),
    http.get(url, () => HttpResponse.json(state.audit)),
    http.post(`${url}/start`, () => apply("start", undefined, () => ({ status: "IN_PROGRESS" }))),
    http.post(`${url}/cancel`, async ({ request }) => {
      const body = (await request.json()) as { reason: string };
      return apply("cancel", body, () => ({ status: "CANCELLED", summary: body.reason }));
    }),
    http.post(`${url}/findings`, async ({ request }) => {
      const body = (await request.json()) as Record<string, never>;
      return apply("add", body, () => ({
        findings: [...(state.audit.findings ?? []), finding({ ...body, id: uuid(10) })],
      }));
    }),
    http.delete(`${url}/findings/:findingId`, ({ params }) =>
      apply(`remove ${String(params.findingId)}`, undefined, () => ({
        findings: (state.audit.findings ?? []).filter((f) => f.id !== params.findingId),
      })),
    ),
    http.post(`${url}/close`, async ({ request }) => {
      const body = (await request.json()) as { outcome: "PASSED"; summary: string };
      return apply("close", body, () => ({ status: "CLOSED", ...body }));
    }),
  );
  return state;
}

export const problem = (status: number, title: string, detail: string) =>
  HttpResponse.json(
    { status, title, detail },
    { status, headers: { "content-type": "application/problem+json" } },
  );

/** What returning to the tab does: every query on screen is fetched again. */
export const refocus = () =>
  act(() => {
    focusManager.setFocused(false);
    focusManager.setFocused(true);
  });
