import { oldestFirst } from "./queries";
import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { problem, refocus } from "@/test/auditStub";
import { edge, node, uuid } from "@/test/fixtures";
import { asset } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const id = uuid(1);
const problemHeaders = { "content-type": "application/problem+json" };

function stubAsset(over: Parameters<typeof asset>[1] = {}) {
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/provenance/assets/:id", () =>
      HttpResponse.json({
        asset: asset(1, over),
        events: [
          {
            eventId: uuid(21),
            type: "CREATE",
            role: "OUTPUT",
            actorSupplierId: "SUP-001",
            hash: "aa",
            prevHashes: [],
            occurredAt: "2026-12-09T08:00:00Z",
            siteId: uuid(901),
          },
        ],
      }),
    ),
    http.get("*/api/provenance/assets/:id/verify", () =>
      HttpResponse.json({ valid: true, eventsChecked: 1 }),
    ),
  );
}

const trace = (direction: string[]) =>
  http.get("*/api/provenance/assets/:id/trace", ({ request }) => {
    direction.push(new URL(request.url).searchParams.get("direction") ?? "");
    return HttpResponse.json({
      root: id,
      nodes: [node(1, { status: "ACTIVE", holderSupplierId: "SUP-002" })],
      edges: [edge(1, 1, 50)].slice(1),
    });
  });

describe("AssetDetailPage", () => {
  it("keepsAnOpenDialogWhenARefreshFails", async () => {
    stubAsset({ holderSupplierId: "SUP-002" });
    server.use(trace([]));
    const user = userEvent.setup();
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    await user.click(await screen.findByRole("button", { name: "Ship" }));
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    server.use(
      http.get("*/api/provenance/assets/:id", () => problem(502, "Bad gateway", "Try again.")),
    );
    refocus();
    expect(await screen.findByText("Bad gateway")).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });

  it("forwardTabOnlyForOfficer", async () => {
    stubAsset();
    const asked: string[] = [];
    server.use(trace(asked));
    const view = openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    await screen.findByRole("tab", { name: "Trace back" });
    expect(screen.queryByRole("tab", { name: "Trace forward" })).not.toBeInTheDocument();
    view.unmount();

    const user = userEvent.setup();
    openAs(current, { roles: ["officer"] }, `/assets/${id}`);
    await user.click(await screen.findByRole("tab", { name: "Trace forward" }));
    await waitFor(() => expect(asked).toContain("forward"));
  });

  it("graphTooLargeExplainsLimit", async () => {
    stubAsset();
    server.use(
      http.get("*/api/provenance/assets/:id/trace", () =>
        HttpResponse.json(
          {
            type: "https://errors.ethicalsource.dev/graph-too-large",
            title: "Unprocessable Content",
            status: 422,
            detail: "Lineage graph has more than 10000 assets",
          },
          { status: 422, headers: problemHeaders },
        ),
      ),
    );
    openAs(current, { roles: ["officer"] }, `/assets/${id}`);
    expect(await screen.findByText(/more than 10000 assets/)).toBeVisible();
    expect(screen.getByText(/open a nearer asset/i)).toBeVisible();
    expect(screen.queryByRole("list", { name: "Trace" })).not.toBeInTheDocument();
  });

  it("notFoundShowsPlain404", async () => {
    server.use(
      http.get("*/api/provenance/assets/:id", () =>
        HttpResponse.json(
          { type: "about:blank", title: "Not Found", status: 404 },
          { status: 404, headers: problemHeaders },
        ),
      ),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    expect(await screen.findByRole("heading", { name: "Asset not found" })).toBeVisible();
    expect(screen.queryByRole("tab")).not.toBeInTheDocument();
  });

  it("holderSeesShipForTheirActiveAsset", async () => {
    stubAsset();
    server.use(trace([]));
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    expect(await screen.findByRole("button", { name: "Ship" })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Receive" })).not.toBeInTheDocument();
  });

  it("consigneeSeesReceiveNotShip", async () => {
    stubAsset({ holderSupplierId: "SUP-001", status: "IN_TRANSIT", consignedTo: "SUP-002" });
    server.use(trace([]));
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    expect(await screen.findByRole("button", { name: "Receive" })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "Ship" })).not.toBeInTheDocument();
  });

  it("eventsAreNumberedOldestFirstEvenWhenTheApiSendsNewestFirst", async () => {
    stubAsset();
    const ev = (n: number, day: number) => ({
      eventId: uuid(n),
      type: "SHIP",
      role: "SUBJECT",
      actorSupplierId: "SUP-001",
      hash: `hash${n}000`,
      prevHashes: [],
      occurredAt: `2026-12-0${day}T08:00:00Z`,
      siteId: null,
    });
    server.use(
      http.get("*/api/provenance/assets/:id", () =>
        HttpResponse.json({ asset: asset(1), events: [ev(23, 3), ev(22, 2), ev(21, 1)] }),
      ),
      http.get("*/api/provenance/assets/:id/verify", () =>
        HttpResponse.json({
          valid: false,
          eventsChecked: 3,
          firstBroken: { eventId: uuid(21), reason: "HASH_MISMATCH" },
        }),
      ),
      trace([]),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, `/assets/${id}`);
    expect(await screen.findByText("Chain check failed at event 1")).toBeVisible();
    expect(
      screen.getByRole("group", { name: "3 ledger events, link 1 of 3 broken" }),
    ).toBeVisible();
    const rows = await screen.findAllByRole("row");
    expect(rows[1]).toHaveTextContent(/^1\D*Shipped.*1 Dec/);
    expect(rows[3]).toHaveTextContent(/^3\D*Shipped.*3 Dec/);
  });

  it("oldestFirstComparesInstantsNotStrings", () => {
    const events = [
      { id: "c", occurredAt: "2026-12-01T08:00:00.123456Z" },
      { id: "b", occurredAt: "2026-12-01T08:00:00.123Z" },
      { id: "a", occurredAt: "2026-12-01T08:00:00Z" },
    ];
    expect(oldestFirst(events).map((e) => e.id)).toEqual(["a", "b", "c"]);
  });
});
