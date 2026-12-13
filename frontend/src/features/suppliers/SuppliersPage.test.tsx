import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { makeAuth, type FakeAuthOptions } from "@/test/fakeAuth";
import { renderApp } from "@/test/renderApp";
import { server } from "@/test/setup";
import { certificate, summary, supplier } from "@/test/supplierFixtures";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

beforeEach(() => {
  vi.stubGlobal("matchMedia", () => ({
    matches: false,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
});

const page = (content: unknown[], number = 0, totalPages = 1, totalElements = content.length) =>
  HttpResponse.json({ content, page: { number, size: 2, totalElements, totalPages } });

function openAs(opts: FakeAuthOptions, path = "/suppliers") {
  current.auth = makeAuth(opts);
  renderApp(path);
}

describe("SuppliersPage", () => {
  it("filtersByStatus", async () => {
    const urls: URL[] = [];
    server.use(
      http.get("*/api/suppliers", ({ request }) => {
        urls.push(new URL(request.url));
        return page([summary()]);
      }),
    );
    const user = userEvent.setup();
    openAs({ roles: ["officer"] });
    await screen.findByRole("link", { name: "Coastal Weavers" });
    expect(urls[0]?.searchParams.get("status")).toBeNull();

    await user.click(screen.getByRole("button", { name: "Pending" }));
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("status")).toBe("PENDING"));
    expect(screen.getByRole("button", { name: "Pending" })).toHaveAttribute("aria-pressed", "true");
  });

  it("searchesByNameAndResetsPage", async () => {
    const urls: URL[] = [];
    server.use(
      http.get("*/api/suppliers", ({ request }) => {
        urls.push(new URL(request.url));
        return page([summary()]);
      }),
    );
    const user = userEvent.setup();
    openAs({ roles: ["officer"] });
    await screen.findByRole("link", { name: "Coastal Weavers" });

    await user.type(screen.getByRole("searchbox", { name: "Search suppliers" }), "coast");
    await waitFor(() => expect(urls.at(-1)?.searchParams.get("q")).toBe("coast"));
    expect(urls.at(-1)?.searchParams.get("page")).toBe("0");
  });

  it("pagesThroughResults", async () => {
    const pages: string[] = [];
    server.use(
      http.get("*/api/suppliers", ({ request }) => {
        const n = Number(new URL(request.url).searchParams.get("page") ?? 0);
        pages.push(String(n));
        return n === 0
          ? page(
              [summary({ id: "A", name: "Alpha" }), summary({ id: "B", name: "Bravo" })],
              0,
              2,
              3,
            )
          : page([summary({ id: "C", name: "Charlie" })], 1, 2, 3);
      }),
    );
    const user = userEvent.setup();
    openAs({ roles: ["officer"] });
    await screen.findByRole("link", { name: "Alpha" });
    expect(screen.getByText("1 to 2 of 3")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Previous" })).toBeDisabled();

    await user.click(screen.getByRole("button", { name: "Next" }));
    await screen.findByRole("link", { name: "Charlie" });
    expect(screen.getByText("3 to 3 of 3")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Next" })).toBeDisabled();
    expect(pages).toEqual(["0", "1"]);
  });

  it("officerCanRegister", async () => {
    server.use(http.get("*/api/suppliers", () => page([summary()])));
    openAs({ roles: ["officer"] });
    await screen.findByRole("link", { name: "Coastal Weavers" });
    expect(screen.getByRole("button", { name: "Register supplier" })).toBeInTheDocument();
  });

  it("auditorCannotRegister", async () => {
    server.use(http.get("*/api/suppliers", () => page([summary()])));
    openAs({ roles: ["auditor"] });
    await screen.findByRole("link", { name: "Coastal Weavers" });
    expect(screen.queryByRole("button", { name: "Register supplier" })).not.toBeInTheDocument();
  });

  it("auditorSeesNoActionButtons", async () => {
    server.use(
      http.get("*/api/suppliers", () => page([summary({ status: "PENDING" })])),
      http.get("*/api/suppliers/SUP-003", () => HttpResponse.json(supplier({ status: "PENDING" }))),
      http.get("*/api/suppliers/SUP-003/certificates", () =>
        HttpResponse.json([certificate({ status: "PENDING_VERIFICATION" })]),
      ),
      http.get("*/api/suppliers/SUP-003/trust-score/history", () => HttpResponse.json([])),
    );
    openAs({ roles: ["auditor"] }, "/suppliers/SUP-003");
    const main = within(await screen.findByRole("main"));
    await main.findByText("GOTS-DEMO-0003");
    await main.findByText("No score changes yet.");
    for (const name of ["Approve", "Reject", "Ban supplier", "Reinstate", "Verify", "Add site"]) {
      expect(main.queryByRole("button", { name })).not.toBeInTheDocument();
    }
    expect(main.queryAllByRole("button")).toEqual([]);
  });
});
