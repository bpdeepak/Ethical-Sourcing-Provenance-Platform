import { screen, within } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { edge, node, uuid, type LineageGraph } from "@/test/fixtures";
import { renderWithClient } from "@/test/renderWithClient";
import { TraceList } from "./TraceList";

const directory = [
  {
    id: "SUP-1",
    name: "Green Valley Cotton Co-op",
    country: "IN",
    sites: [{ id: uuid(900), name: "Green Valley Farm", kind: "FARM", latitude: 1, longitude: 2 }],
  },
  { id: "SUP-9", name: "Secret Holder Ltd", country: "IN", sites: [] },
];

const useDirectoryResponse = (entries: unknown[]) =>
  server.use(http.get("*/api/suppliers/directory", () => HttpResponse.json(entries)));

describe("TraceList", () => {
  it("redactedFieldsAreNeverFilledFromDirectory", async () => {
    useDirectoryResponse(directory);
    // Node 2 is visible and held by the directory-known SUP-9, so a fallback could leak that name into node 1.
    const g: LineageGraph = {
      root: uuid(1),
      nodes: [
        node(1, {
          status: "ACTIVE",
          holderSupplierId: null,
          originSiteId: null,
          originType: "CREATE",
        }),
        node(2, {
          status: "ACTIVE",
          quantity: 250,
          holderSupplierId: "SUP-9",
          originAt: "2026-12-07T08:14:00Z",
        }),
      ],
      edges: [],
    };
    renderWithClient(<TraceList graph={g} direction="back" />);
    expect(await screen.findByText(/Secret Holder Ltd/)).toBeInTheDocument();
    const redacted = screen.getByText(/Holder of the 500 kg/);
    expect(redacted).toHaveTextContent("Not visible to you");
    expect(redacted).not.toHaveTextContent("Secret Holder Ltd");
    expect(screen.getAllByText(/Secret Holder Ltd/)).toHaveLength(1);
    expect(screen.queryByText("Green Valley Farm")).toBeInTheDocument();
    expect(screen.getAllByText("Not visible to you").length).toBeGreaterThanOrEqual(2);
  });

  it("unknownSupplierShowsIdInMono", async () => {
    let asked = false;
    server.use(
      http.get("*/api/suppliers/directory", () => {
        asked = true;
        return HttpResponse.json([]);
      }),
    );
    const g: LineageGraph = {
      root: uuid(1),
      nodes: [node(1, { originActorSupplierId: "SUP-404", originSiteId: null })],
      edges: [],
    };
    renderWithClient(<TraceList graph={g} direction="back" />);
    const id = await screen.findByText("SUP-404");
    expect(id.tagName).toBe("CODE");
    await new Promise((r) => setTimeout(r, 50));
    expect(asked).toBe(true);
    expect(screen.getByText("SUP-404")).toBeInTheDocument();
  });

  it("diamondShowsSharedAssetOnceWithLink", async () => {
    useDirectoryResponse(directory);
    const g: LineageGraph = {
      root: uuid(1),
      nodes: [
        node(1, { depth: 0, originType: "TRANSFORM" }),
        node(2, { depth: 0, originType: "TRANSFORM" }),
        node(3, { depth: 1, originType: "TRANSFORM" }),
      ],
      edges: [
        edge(3, 1, 50, { recordedAt: "2026-12-09T10:00:00Z" }),
        edge(3, 2, 51, { recordedAt: "2026-12-09T11:00:00Z" }),
      ],
    };
    renderWithClient(<TraceList graph={g} direction="back" />);
    await screen.findAllByText("Green Valley Farm");
    expect(screen.getAllByTitle(uuid(3))).toHaveLength(1);
    const links = screen.getAllByRole("link", { name: /also used in step/i });
    expect(links).toHaveLength(2);
    const list = screen.getByRole("list", { name: /trace/i });
    expect(within(list).getAllByRole("listitem")).toHaveLength(2);
  });
});
