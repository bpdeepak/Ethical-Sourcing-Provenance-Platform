import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { alert, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

function stubList(urls: URL[], total = 1) {
  server.use(
    http.get("*/api/suppliers/directory", () =>
      HttpResponse.json([{ id: "SUP-002", name: "Kaveri Mills", sites: [] }]),
    ),
    http.get("*/api/compliance/alerts", ({ request }) => {
      urls.push(new URL(request.url));
      return HttpResponse.json(paged([alert()], total));
    }),
  );
}

const param = (urls: URL[], name: string) => urls.at(-1)?.searchParams.get(name);

describe("AlertsPage", () => {
  it("opensOnOpenAlertsAndFiltersThroughTheUrl", async () => {
    const urls: URL[] = [];
    stubList(urls, 45);
    const user = userEvent.setup();
    openAs(current, { roles: ["officer"] }, "/alerts");

    const link = await screen.findByRole("link", { name: "Yield exceeded at SUP-002" });
    expect(link).toHaveAttribute("href", `/alerts/${uuid(1)}`);
    expect(param(urls, "status")).toBe("OPEN");
    const status = within(screen.getByRole("group", { name: "Status" }));
    expect(status.getByRole("button", { name: "Open" })).toHaveAttribute("aria-pressed", "true");

    await user.click(status.getByRole("button", { name: "All" }));
    await waitFor(() => expect(param(urls, "status")).toBeNull());
    expect(status.getByRole("button", { name: "All" })).toHaveAttribute("aria-pressed", "true");

    const severity = within(screen.getByRole("group", { name: "Severity" }));
    await user.click(severity.getByRole("button", { name: "High" }));
    await waitFor(() => expect(param(urls, "severity")).toBe("HIGH"));

    await user.selectOptions(screen.getByRole("combobox", { name: "Supplier" }), "SUP-002");
    await waitFor(() => expect(param(urls, "supplierId")).toBe("SUP-002"));

    await user.click(screen.getByRole("button", { name: "Next" }));
    await waitFor(() => expect(param(urls, "page")).toBe("1"));
    expect(param(urls, "severity")).toBe("HIGH");
  });

  it("readsEveryFilterFromTheUrl", async () => {
    const urls: URL[] = [];
    stubList(urls, 45);
    openAs(
      current,
      { roles: ["officer"] },
      "/alerts?status=RESOLVED&severity=LOW&supplierId=SUP-002&page=1",
    );
    await screen.findByRole("link", { name: "Yield exceeded at SUP-002" });
    expect(param(urls, "status")).toBe("RESOLVED");
    expect(param(urls, "severity")).toBe("LOW");
    expect(param(urls, "supplierId")).toBe("SUP-002");
    expect(param(urls, "page")).toBe("1");
    expect(screen.getByRole("combobox", { name: "Supplier" })).toHaveValue("SUP-002");
  });

  it("auditorGetsTheForbiddenPage", async () => {
    openAs(current, { roles: ["auditor"] }, "/alerts");
    expect(await screen.findByRole("heading", { name: "No access" })).toBeInTheDocument();
  });

  it("doesNotBlameTheFiltersPastTheLastPage", async () => {
    stubList([]);
    server.use(http.get("*/api/compliance/alerts", () => HttpResponse.json(paged([], 45))));
    openAs(current, { roles: ["officer"] }, "/alerts?page=7");
    expect(await screen.findByText("Nothing on this page")).toBeInTheDocument();
    expect(screen.queryByText("No alerts match these filters.")).not.toBeInTheDocument();
  });
});
