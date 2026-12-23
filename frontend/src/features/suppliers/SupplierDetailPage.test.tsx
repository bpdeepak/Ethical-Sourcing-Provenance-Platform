import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { action, paged } from "@/test/complianceFixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

function stub(status = "APPROVED") {
  const history: string[] = [];
  server.use(
    http.get("*/api/suppliers/SUP-002", () =>
      HttpResponse.json({
        id: "SUP-002",
        name: "Kaveri Mills",
        country: "IN",
        contactEmail: "ops@kaveri.example",
        status,
        trustScore: 70,
        sites: [],
        version: 1,
      }),
    ),
    http.get("*/api/suppliers/SUP-002/certificates", () => HttpResponse.json([])),
    http.get("*/api/suppliers/SUP-002/trust-score/history", () => HttpResponse.json([])),
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/compliance/auditors", () => HttpResponse.json([])),
    http.get("*/api/actions", ({ request }) => {
      history.push(new URL(request.url).search);
      return HttpResponse.json(
        paged([action({ action: "supplier.approve", subjectType: "SUPPLIER" })]),
      );
    }),
  );
  return history;
}

const open = (role: string) => openAs(current, { roles: [role] }, "/suppliers/SUP-002");
const link = (name: string) => screen.queryByRole("link", { name });
const schedule = () => screen.queryByRole("button", { name: "Schedule audit" });

describe("SupplierDetailPage", () => {
  it("givesAnOfficerTheLinksSchedulingAndHistory", async () => {
    const history = stub();
    const user = userEvent.setup();
    open("officer");
    expect(await screen.findByText("Supplier approved")).toBeInTheDocument();
    expect(history[0]).toBe("?subjectType=SUPPLIER&subjectId=SUP-002&page=0&size=50");
    expect(link("Alerts for this supplier")).toHaveAttribute("href", "/alerts?supplierId=SUP-002");
    expect(link("Audits of this supplier")).toHaveAttribute("href", "/audits?supplierId=SUP-002");
    expect(link("Batches this supplier made")).toHaveAttribute("href", "/assets?madeBy=SUP-002");
    await user.click(schedule()!);
    expect(await screen.findByRole("dialog", { name: "Schedule audit" })).toBeInTheDocument();
  });

  it("doesNotOfferToAuditARejectedSupplier", async () => {
    stub("REJECTED");
    open("officer");
    expect(await screen.findByText("Supplier approved")).toBeInTheDocument();
    expect(schedule()).not.toBeInTheDocument();
    expect(link("Audits of this supplier")).toBeInTheDocument();
  });

  it("givesAnAuditorOnlyTheAuditsLink", async () => {
    const history = stub();
    open("auditor");
    expect(await screen.findByRole("link", { name: "Audits of this supplier" })).toBeVisible();
    expect(link("Alerts for this supplier")).not.toBeInTheDocument();
    expect(link("Batches this supplier made")).not.toBeInTheDocument();
    expect(link("Assets held by this supplier")).not.toBeInTheDocument();
    expect(schedule()).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "History" })).not.toBeInTheDocument();
    expect(history).toEqual([]);
  });
});
