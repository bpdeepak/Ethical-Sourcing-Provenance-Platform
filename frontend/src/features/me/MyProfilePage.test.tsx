import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { problem } from "@/test/auditStub";
import { renderWithClient } from "@/test/renderWithClient";
import { server } from "@/test/setup";
import { supplier } from "@/test/supplierFixtures";
import { MyProfilePage } from "./MyProfilePage";

describe("MyProfilePage", () => {
  it("supplierEditsOwnSitesOnly", async () => {
    const asked: string[] = [];
    const posted: unknown[] = [];
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
      ),
      http.get("*/api/suppliers/:id", ({ params }) => {
        asked.push(String(params.id));
        return HttpResponse.json(supplier({ id: "SUP-007", name: "Sundar Textiles" }));
      }),
      http.post("*/api/suppliers/SUP-007/sites", async ({ request }) => {
        posted.push(await request.json());
        return HttpResponse.json({});
      }),
    );
    const user = userEvent.setup();
    renderWithClient(<MyProfilePage />);
    await screen.findByRole("heading", { name: "Sundar Textiles" });
    expect(asked).toEqual(["SUP-007"]);

    await user.click(screen.getByRole("button", { name: "Add site" }));
    await user.type(screen.getByLabelText("Site name"), "North gin");
    const lat = screen.getByLabelText("Latitude");
    const lon = screen.getByLabelText("Longitude");

    await user.type(lat, "91");
    await user.type(lon, "80.2707");
    await user.click(screen.getByRole("button", { name: "Save site" }));
    expect(await screen.findByText("Latitude must be between -90 and 90")).toBeInTheDocument();

    await user.clear(lat);
    await user.type(lat, "12.1234567");
    await user.click(screen.getByRole("button", { name: "Save site" }));
    expect(await screen.findByText("Latitude can have at most 6 decimals")).toBeInTheDocument();

    await user.clear(lat);
    await user.type(lat, "12.123456");
    await user.clear(lon);
    await user.type(lon, "181");
    await user.click(screen.getByRole("button", { name: "Save site" }));
    expect(await screen.findByText("Longitude must be between -180 and 180")).toBeInTheDocument();
    expect(posted).toEqual([]);

    await user.clear(lon);
    await user.type(lon, "-80.5");
    await user.click(screen.getByRole("button", { name: "Save site" }));
    await waitFor(() =>
      expect(posted).toEqual([
        { name: "North gin", kind: "FARM", latitude: 12.123456, longitude: -80.5 },
      ]),
    );
  });

  it("showsSavedAfterProfileSave", async () => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
      ),
      http.get("*/api/suppliers/SUP-007", () => HttpResponse.json(supplier({ id: "SUP-007" }))),
      http.put("*/api/suppliers/SUP-007/profile", () => HttpResponse.json(supplier())),
    );
    const user = userEvent.setup();
    renderWithClient(<MyProfilePage />);
    await user.click(await screen.findByRole("button", { name: "Save profile" }));
    expect(await screen.findByText("Saved")).toBeInTheDocument();
  });

  it("refetchedValuesReplaceCleanFieldsButNotEdits", async () => {
    let name = "Sundar Textiles";
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
      ),
      http.get("*/api/suppliers/SUP-007", () =>
        HttpResponse.json(supplier({ id: "SUP-007", name })),
      ),
    );
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const user = userEvent.setup();
    render(
      <QueryClientProvider client={client}>
        <MyProfilePage />
      </QueryClientProvider>,
    );
    const field = await screen.findByLabelText("Name");
    expect(field).toHaveValue("Sundar Textiles");

    name = "Sundar Textiles Ltd";
    await client.invalidateQueries({ queryKey: ["supplier", "SUP-007"] });
    await waitFor(() => expect(screen.getByLabelText("Name")).toHaveValue("Sundar Textiles Ltd"));

    await user.type(screen.getByLabelText("Name"), " India");
    name = "Sundar Group";
    await client.invalidateQueries({ queryKey: ["supplier", "SUP-007"] });
    await screen.findByRole("heading", { name: "Sundar Group" });
    expect(screen.getByLabelText("Name")).toHaveValue("Sundar Textiles Ltd India");
  });

  it("savedClearsOnFurtherEdits", async () => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
      ),
      http.get("*/api/suppliers/SUP-007", () => HttpResponse.json(supplier({ id: "SUP-007" }))),
      http.put("*/api/suppliers/SUP-007/profile", () => HttpResponse.json(supplier())),
    );
    const user = userEvent.setup();
    renderWithClient(<MyProfilePage />);
    await user.click(await screen.findByRole("button", { name: "Save profile" }));
    await screen.findByText("Saved");
    await user.type(screen.getByLabelText("Name"), "x");
    expect(screen.queryByText("Saved")).not.toBeInTheDocument();
  });

  it("noLinkedSupplierSaysSo", async () => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: null }),
      ),
    );
    renderWithClient(<MyProfilePage />);
    expect(await screen.findByText("Your account is not linked to a supplier.")).toBeVisible();
  });

  it.each([
    ["account", ["me"], "*/api/suppliers/me"],
    ["supplier", ["supplier", "SUP-007"], "*/api/suppliers/SUP-007"],
  ])("aFailedRefreshOfThe %s KeepsWhatWasTyped", async (_, queryKey, url) => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
      ),
      http.get("*/api/suppliers/SUP-007", () => HttpResponse.json(supplier({ id: "SUP-007" }))),
    );
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const user = userEvent.setup();
    render(
      <QueryClientProvider client={client}>
        <MyProfilePage />
      </QueryClientProvider>,
    );
    const field = await screen.findByLabelText("Name");
    await user.clear(field);
    await user.type(field, "Typed name");
    server.use(http.get(url, () => problem(502, "Bad gateway", "Try again.")));
    await client.invalidateQueries({ queryKey });
    expect(await screen.findByText("Bad gateway")).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveValue("Typed name");
  });
});
