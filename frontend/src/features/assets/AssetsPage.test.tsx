import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { asset, assetPage } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";
import { supplier } from "@/test/supplierFixtures";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

function stubList(urls: URL[], total = 1) {
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/provenance/assets", ({ request }) => {
      urls.push(new URL(request.url));
      return HttpResponse.json(assetPage([asset(1)], 0, 20, total));
    }),
  );
}

describe("AssetsPage", () => {
  it("holderLinkFromSupplierDetailFiltersTheList", async () => {
    const urls: URL[] = [];
    stubList(urls);
    server.use(
      http.get("*/api/suppliers/SUP-003", () => HttpResponse.json(supplier())),
      http.get("*/api/suppliers/SUP-003/certificates", () => HttpResponse.json([])),
      http.get("*/api/suppliers/SUP-003/trust-score/history", () => HttpResponse.json([])),
    );
    const user = userEvent.setup();
    openAs(current, { roles: ["officer"] }, "/suppliers/SUP-003");
    await user.click(await screen.findByRole("link", { name: /Assets held by this supplier/ }));
    await screen.findByRole("heading", { name: "Assets" });
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("holder")).toBe("SUP-003"));
  });

  it("madeByAndHolderFiltersClearOneAtATime", async () => {
    const urls: URL[] = [];
    stubList(urls);
    const user = userEvent.setup();
    openAs(current, { roles: ["officer"] }, "/assets?madeBy=SUP-002&holder=SUP-003");
    await screen.findByRole("link", { name: "Cotton" });
    expect(urls.at(-1)?.searchParams.get("madeBy")).toBe("SUP-002");
    expect(urls.at(-1)?.searchParams.get("holder")).toBe("SUP-003");

    await user.click(screen.getByRole("button", { name: /Made by SUP-002/ }));
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("madeBy")).toBeNull());
    expect(urls.at(-1)?.searchParams.get("holder")).toBe("SUP-003");
    expect(screen.getByRole("button", { name: /Held by SUP-003/ })).toBeInTheDocument();
  });

  it("filtersByStatusAndMaterialAndPages", async () => {
    const urls: URL[] = [];
    stubList(urls, 45);
    const user = userEvent.setup();
    openAs(current, { roles: ["officer"] }, "/assets");
    await screen.findByRole("link", { name: "Cotton" });

    await user.click(screen.getByRole("button", { name: "In transit" }));
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("status")).toBe("IN_TRANSIT"));

    await user.type(screen.getByRole("searchbox", { name: "Filter by material" }), "yarn");
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("material")).toBe("YARN"));
    expect(urls.at(-1)?.searchParams.get("status")).toBe("IN_TRANSIT");

    await user.click(screen.getByRole("button", { name: "Next" }));
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("page")).toBe("1"));
    expect(urls.at(-1)?.searchParams.get("material")).toBe("YARN");
  });

  it("supplierSplitsHeldAndIncoming", async () => {
    server.use(
      http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
      http.get("*/api/provenance/assets", () =>
        HttpResponse.json(
          assetPage([
            asset(1),
            asset(2, {
              material: "YARN",
              holderSupplierId: "SUP-001",
              status: "IN_TRANSIT",
              consignedTo: "SUP-002",
            }),
          ]),
        ),
      ),
    );
    const user = userEvent.setup();
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/assets");
    expect(await screen.findByRole("link", { name: "Cotton" })).toBeVisible();
    expect(screen.queryByRole("link", { name: "Yarn" })).not.toBeInTheDocument();
    await user.click(screen.getByRole("tab", { name: /Incoming/ }));
    expect(await screen.findByRole("link", { name: "Yarn" })).toBeVisible();
  });

  it("myAssetsSaysWhenOnlyTheNewestAreShown", async () => {
    server.use(
      http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
      http.get("*/api/provenance/assets", () =>
        HttpResponse.json(assetPage([asset(1)], 0, 100, 250)),
      ),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/assets");
    expect(await screen.findByText("Showing the newest 1 of 250")).toBeVisible();
  });

  it("heldTabHidesConsumedAssets", async () => {
    server.use(
      http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
      http.get("*/api/provenance/assets", () =>
        HttpResponse.json(
          assetPage([asset(1), asset(2, { material: "YARN", status: "CONSUMED" })]),
        ),
      ),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/assets");
    expect(await screen.findByRole("link", { name: "Cotton" })).toBeVisible();
    expect(screen.queryByRole("link", { name: "Yarn" })).not.toBeInTheDocument();
    expect(screen.getByRole("tab", { name: /Held/ })).toHaveTextContent("1");
  });

  it("saysWhenSupplierNamesCouldNotBeLoaded", async () => {
    server.use(
      http.get("*/api/suppliers/directory", () => new HttpResponse(null, { status: 400 })),
      http.get("*/api/provenance/assets", () => HttpResponse.json(assetPage([asset(1)]))),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/assets");
    expect(
      await screen.findByText("Supplier names could not be loaded, so ids are shown instead."),
    ).toBeVisible();
  });

  it("doesNotBlameTheFiltersPastTheLastPage", async () => {
    server.use(
      http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
      http.get("*/api/provenance/assets", () => HttpResponse.json(assetPage([], 7, 20, 45))),
    );
    openAs(current, { roles: ["officer"] }, "/assets?page=7");
    expect(await screen.findByText("Nothing on this page")).toBeInTheDocument();
    expect(screen.queryByText("No assets match these filters.")).not.toBeInTheDocument();
  });
});
