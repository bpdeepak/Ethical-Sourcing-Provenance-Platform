import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, renderHook, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { useLedgerWrite } from "./useLedgerWrite";

const result = {
  type: "CREATE",
  eventId: "e0000000-0000-4000-8000-000000000001",
  hash: "abc",
  replayed: false,
  assets: [],
};
const body = { material: "COTTON", quantity: 500, unit: "kg", siteId: "s" };

function setup() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
  return renderHook(() => useLedgerWrite("/api/provenance/assets", () => body), { wrapper });
}

describe("useLedgerWrite", () => {
  it("retriesReuseRequestId", async () => {
    const sent: { requestId: string }[] = [];
    let call = 0;
    server.use(
      http.post("*/api/provenance/assets", async ({ request }) => {
        sent.push((await request.json()) as { requestId: string });
        call += 1;
        return call === 1 ? HttpResponse.error() : HttpResponse.json(result);
      }),
    );
    const { result: hook } = setup();
    const first = hook.current.requestId;
    await act(() => hook.current.submit().catch(() => undefined));
    await waitFor(() => expect(hook.current.problem).not.toBeNull());
    expect(hook.current.requestId).toBe(first);
    await act(() => hook.current.submit());
    expect(sent.map((b) => b.requestId)).toEqual([first, first]);
  });

  it("doubleClickSendsOnce", async () => {
    let calls = 0;
    server.use(
      http.post("*/api/provenance/assets", async () => {
        calls += 1;
        await new Promise((r) => setTimeout(r, 30));
        return HttpResponse.json(result);
      }),
    );
    const { result: hook } = setup();
    await act(async () => {
      const [a, b] = await Promise.all([hook.current.submit(), hook.current.submit()]);
      expect(a).toEqual(b);
    });
    expect(calls).toBe(1);
  });

  it("newFormGetsNewRequestId", async () => {
    server.use(http.post("*/api/provenance/assets", () => HttpResponse.json(result)));
    const a = setup();
    const b = setup();
    expect(a.result.current.requestId).not.toBe(b.result.current.requestId);
    const before = a.result.current.requestId;
    await act(() => a.result.current.submit());
    expect(a.result.current.requestId).not.toBe(before);
  });

  it("disablesWhilePendingAndKeepsApiProblem", async () => {
    server.use(
      http.post("*/api/provenance/assets", () =>
        HttpResponse.json(
          { type: "x", title: "Supplier service unavailable", status: 503 },
          {
            status: 503,
            headers: { "retry-after": "5", "content-type": "application/problem+json" },
          },
        ),
      ),
    );
    const { result: hook } = setup();
    await act(() => hook.current.submit().catch(() => undefined));
    expect(hook.current.pending).toBe(false);
    expect(hook.current.problem).toMatchObject({ status: 503, retryAfterSeconds: 5 });
  });
});
