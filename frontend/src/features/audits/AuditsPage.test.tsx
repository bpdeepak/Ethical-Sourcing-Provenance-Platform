import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { directory } from "@/test/auditStub";
import { audit, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

function stub(rows = [audit({ findings: null })]) {
  const queries: string[] = [];
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json(directory)),
    http.get("*/api/compliance/audits", ({ request }) => {
      queries.push(new URL(request.url).search);
      return HttpResponse.json(paged(rows));
    }),
  );
  return queries;
}

const open = (role: string, path = "/audits") =>
  openAs(current, { roles: [role], supplierId: "SUP-002" }, path);

describe("AuditsPage", () => {
  it("listsEveryStatusAndTakesFiltersFromTheUrl", async () => {
    const queries = stub();
    const user = userEvent.setup();
    open("officer", "/audits?supplierId=SUP-002");
    expect(
      await screen.findByRole("link", { name: "SA8000 audit of Kaveri Mills" }),
    ).toHaveAttribute("href", `/audits/${uuid(3)}`);
    expect(queries[0]).toBe("?supplierId=SUP-002&page=0&size=20");
    await user.click(screen.getByRole("button", { name: "In progress" }));
    await waitFor(() => expect(queries.at(-1)).toContain("status=IN_PROGRESS"));
    expect(screen.getByRole("button", { name: "Schedule audit" })).toBeInTheDocument();
    expect(screen.queryByText(/finding/i)).not.toBeInTheDocument();
  });

  it("supplierSeesMyAuditsWithoutSchedulingOrASupplierFilter", async () => {
    stub([]);
    open("supplier");
    expect(await screen.findByRole("heading", { name: "My audits" })).toBeInTheDocument();
    expect(await screen.findByText("No audits match these filters.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Schedule audit" })).not.toBeInTheDocument();
    expect(screen.queryByRole("combobox", { name: "Supplier" })).not.toBeInTheDocument();
  });

  it("keepsThePageInTheUrl", async () => {
    const queries = stub();
    const user = userEvent.setup();
    open("officer", "/audits?page=1");
    await screen.findByRole("link", { name: "SA8000 audit of Kaveri Mills" });
    expect(queries[0]).toBe("?page=1&size=20");
    await user.click(screen.getByRole("button", { name: "Previous" }));
    await waitFor(() => expect(queries.at(-1)).toBe("?page=0&size=20"));
  });

  it("doesNotBlameTheFiltersPastTheLastPage", async () => {
    stub();
    server.use(http.get("*/api/compliance/audits", () => HttpResponse.json(paged([], 45))));
    open("officer", "/audits?page=7");
    expect(await screen.findByText("Nothing on this page")).toBeInTheDocument();
    expect(screen.queryByText("No audits match these filters.")).not.toBeInTheDocument();
  });
});
