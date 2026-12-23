import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { createMemoryHistory } from "@tanstack/react-router";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/test/setup";
import { makeAuth, type FakeAuthOptions } from "@/test/fakeAuth";
import { ThemeProvider } from "@/theme/ThemeProvider";
import { AppRouter } from "./router";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

beforeEach(() => {
  vi.stubGlobal("matchMedia", () => ({
    matches: false,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
});

async function openAs(opts: FakeAuthOptions, path: string) {
  current.auth = makeAuth(opts);
  server.use(
    http.get("*/api/compliance/audits", () =>
      HttpResponse.json({
        content: [],
        page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      }),
    ),
    http.get("*/api/suppliers", () =>
      HttpResponse.json({
        content: [],
        page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      }),
    ),
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ThemeProvider>
        <AppRouter history={createMemoryHistory({ initialEntries: [path] })} />
      </ThemeProvider>
    </QueryClientProvider>,
  );
  return screen.findByRole("navigation", { name: /^(Oversight|My supply chain)$/ });
}

const navLinks = () => screen.getAllByRole("link").map((a) => a.textContent);

describe("Shell", () => {
  it("officerSeesSuppliersAndAssets", async () => {
    const nav = await openAs({ roles: ["officer"] }, "/");
    expect(within(nav).getByRole("link", { name: "Suppliers" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(within(nav).getByRole("link", { name: "Assets" })).toBeInTheDocument();
    expect(within(nav).getByRole("link", { name: "Alerts" })).toBeInTheDocument();
    expect(within(nav).getByRole("link", { name: "Audits" })).toBeInTheDocument();
    expect(within(nav).queryByRole("link", { name: "My assets" })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Suppliers" })).toBeInTheDocument();
    expect(screen.getByRole("group", { name: "Theme" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Asha Rao/ })).toBeInTheDocument();
  });

  it("supplierSeesOwnNavOnly", async () => {
    const nav = await openAs({ roles: ["supplier"], supplierId: "SUP-001" }, "/");
    expect(within(nav).getByRole("link", { name: "My assets" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(navLinks()).not.toContain("Suppliers");
    expect(navLinks()).not.toContain("Assets");
    expect(within(nav).getByRole("link", { name: "My audits" })).toBeInTheDocument();
  });

  it("auditorLandsOnMyAudits", async () => {
    const nav = await openAs({ roles: ["auditor"] }, "/");
    const links = within(nav).getAllByRole("link");
    expect(links.map((a) => a.textContent)).toEqual(["My audits", "Suppliers"]);
    expect(links[0]).toHaveAttribute("aria-current", "page");
  });

  it("officerWhoIsAlsoAnAuditorStillLandsOnSuppliers", async () => {
    const nav = await openAs({ roles: ["officer", "auditor"] }, "/");
    expect(within(nav).getByRole("link", { name: "Suppliers" })).toHaveAttribute(
      "aria-current",
      "page",
    );
    expect(within(nav).getByRole("link", { name: "Audits" })).toBeInTheDocument();
    expect(within(nav).queryByRole("link", { name: "My audits" })).not.toBeInTheDocument();
  });

  it.each([["officer"], ["auditor"], ["supplier"]])(
    "%s has the bell in the top bar",
    async (role) => {
      await openAs({ roles: [role], supplierId: "SUP-001" }, "/");
      expect(screen.getByRole("link", { name: "Notifications" })).toHaveAttribute(
        "href",
        "/notifications",
      );
      expect(screen.getByRole("status")).toBeEmptyDOMElement();
    },
  );

  it("wrongRoleGets403Page", async () => {
    await openAs({ roles: ["supplier"], supplierId: "SUP-001" }, "/suppliers");
    expect(await screen.findByRole("heading", { name: "No access" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Go to my assets" })).toHaveAttribute(
      "href",
      "/my/assets",
    );
  });

  it("auditorCannotOpenAssets", async () => {
    await openAs({ roles: ["auditor"] }, "/assets");
    expect(await screen.findByRole("heading", { name: "No access" })).toBeInTheDocument();
  });
});
