import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { makeAuth } from "@/test/fakeAuth";
import { asset, uuid, writeResult } from "@/test/fixtures";
import { renderWithClient } from "@/test/renderWithClient";
import { server } from "@/test/setup";
import { supplier } from "@/test/supplierFixtures";
import { ShipDialog } from "./ShipDialog";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(() => {
  current.auth = makeAuth({ roles: ["supplier"], supplierId: "SUP-002" });
});

const site = uuid(901);
const directory = [
  { id: "SUP-002", name: "Deccan Spinning Mills", country: "IN", sites: [] },
  { id: "SUP-003", name: "Coastal Weavers", country: "IN", sites: [] },
  { id: "SUP-004", name: "Indigo Garments", country: "IN", sites: [] },
];

function stub() {
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json(directory)),
    http.get("*/api/suppliers/SUP-002", () =>
      HttpResponse.json(
        supplier({
          id: "SUP-002",
          sites: [{ id: site, name: "Deccan Mill", kind: "MILL", latitude: 1, longitude: 2 }],
        }),
      ),
    ),
  );
}

describe("ShipDialog", () => {
  it("consigneeComesFromDirectoryExcludingSelf", async () => {
    stub();
    renderWithClient(<ShipDialog asset={asset(1)} onClose={() => {}} />);
    const select = await screen.findByLabelText("Ship to");
    await within(select).findByRole("option", { name: "Coastal Weavers" });
    const names = within(select)
      .getAllByRole("option")
      .map((o) => o.textContent);
    expect(names).toContain("Indigo Garments");
    expect(names).not.toContain("Deccan Spinning Mills");
  });

  it("cannotShipToSelf", async () => {
    stub();
    let posted = false;
    server.use(
      http.post("*/api/provenance/assets/:id/shipments", () => {
        posted = true;
        return HttpResponse.json(writeResult({ type: "SHIP" }));
      }),
    );
    const user = userEvent.setup();
    renderWithClient(<ShipDialog asset={asset(1)} onClose={() => {}} />);
    await screen.findByRole("option", { name: "Coastal Weavers" });
    await screen.findByRole("option", { name: "Deccan Mill" });
    expect(screen.queryByRole("option", { name: "Deccan Spinning Mills" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Ship" }));
    expect(await screen.findByText("Choose who receives it")).toBeVisible();
    expect(posted).toBe(false);
  });

  it("sendsConsigneeAndSite", async () => {
    stub();
    let body: unknown;
    server.use(
      http.post("*/api/provenance/assets/:id/shipments", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json(writeResult({ type: "SHIP" }));
      }),
    );
    const user = userEvent.setup();
    const onClose = vi.fn();
    renderWithClient(<ShipDialog asset={asset(1)} onClose={onClose} />);
    await screen.findByRole("option", { name: "Coastal Weavers" });
    await screen.findByRole("option", { name: "Deccan Mill" });
    await user.selectOptions(screen.getByLabelText("Ship to"), "SUP-003");
    await user.selectOptions(screen.getByLabelText("Site"), site);
    await user.click(screen.getByRole("button", { name: "Ship" }));
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(body).toMatchObject({ to: "SUP-003", siteId: site });
  });
});
