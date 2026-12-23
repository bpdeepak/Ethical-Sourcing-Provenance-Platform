import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { action, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

function stub(rows = [action()]) {
  const queries: string[] = [];
  server.use(
    http.get("*/api/actions", ({ request }) => {
      queries.push(new URL(request.url).search);
      return HttpResponse.json(paged(rows));
    }),
  );
  return queries;
}

const open = (path = "/actions", role = "officer") => openAs(current, { roles: [role] }, path);
const rowOf = (text: string) => within(screen.getByText(text, { selector: "td" }).closest("tr")!);

describe("ActionsPage", () => {
  it("showsWhoDidWhatAndLinksSubjectsThatHaveAPage", async () => {
    stub([
      action(),
      action({ eventId: uuid(6), action: "audit.start", subjectType: "AUDIT", subjectId: uuid(3) }),
      action({
        eventId: uuid(7),
        action: "supplier.ban",
        subjectType: "SUPPLIER",
        subjectId: "SUP-002",
        actorId: "abcdef1234567890",
        actorName: null,
        actorRoles: ["officer", "auditor"],
      }),
      action({
        eventId: uuid(8),
        action: "thing.done",
        subjectType: "THING",
        subjectId: "T-1",
        actorId: "system",
        actorName: null,
        actorRoles: [],
      }),
    ]);
    open();
    expect(await screen.findByRole("link", { name: "Alert 00000001" })).toHaveAttribute(
      "href",
      `/alerts/${uuid(1)}`,
    );
    expect(screen.getByRole("link", { name: "Audit 00000003" })).toHaveAttribute(
      "href",
      `/audits/${uuid(3)}`,
    );
    expect(screen.getByRole("link", { name: "Supplier SUP-002" })).toHaveAttribute(
      "href",
      "/suppliers/SUP-002",
    );
    const unknown = rowOf("thing.done");
    expect(unknown.getByText("Thing T-1")).toBeInTheDocument();
    expect(unknown.queryByRole("link")).not.toBeInTheDocument();
    expect(unknown.getByRole("button", { name: "Filter by System" })).toBeInTheDocument();
    const banned = rowOf("Supplier banned");
    expect(banned.getByRole("button", { name: "Filter by abcdef12" })).toBeInTheDocument();
    expect(banned.getByText("Officer, Auditor")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Action log" })).toBeInTheDocument();
  });

  it("takesFiltersFromTheUrlAndResetsThePageWhenTheyChange", async () => {
    const queries = stub();
    const user = userEvent.setup();
    open("/actions?action=alert.resolve&subjectType=ALERT&actorId=u-1&page=1");
    expect(await screen.findByText("Actions by Asha Rao")).toBeInTheDocument();
    expect(queries[0]).toBe("?actorId=u-1&action=alert.resolve&subjectType=ALERT&page=1&size=20");
    await user.selectOptions(screen.getByRole("combobox", { name: "Action" }), "audit.close");
    await waitFor(() =>
      expect(queries.at(-1)).toBe(
        "?actorId=u-1&action=audit.close&subjectType=ALERT&page=0&size=20",
      ),
    );
    await user.selectOptions(screen.getByRole("combobox", { name: "Subject type" }), "");
    await user.click(screen.getByRole("button", { name: /Clear person filter/ }));
    await waitFor(() => expect(queries.at(-1)).toBe("?action=audit.close&page=0&size=20"));
  });

  it("filtersByThePersonWhoseNameIsClicked", async () => {
    const queries = stub();
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("button", { name: "Filter by Asha Rao" }));
    await waitFor(() => expect(queries.at(-1)).toBe("?actorId=u-1&page=0&size=20"));
    expect(await screen.findByText("Actions by Asha Rao")).toBeInTheDocument();
  });

  it("keepsUnknownFilterValuesSelectedAndSaysWhenNothingMatches", async () => {
    stub([]);
    open("/actions?action=thing.done&subjectType=THING&actorId=abcdef1234567890");
    expect(await screen.findByText("No actions match these filters.")).toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "Action" })).toHaveValue("thing.done");
    expect(screen.getByRole("combobox", { name: "Subject type" })).toHaveValue("THING");
    expect(screen.getByText("Actions by abcdef12")).toBeInTheDocument();
  });

  it("isForOfficersOnly", async () => {
    open("/actions", "auditor");
    expect(await screen.findByText("Your role cannot open this page.")).toBeInTheDocument();
  });

  it("doesNotBlameTheFiltersPastTheLastPage", async () => {
    server.use(http.get("*/api/actions", () => HttpResponse.json(paged([], 45))));
    open("/actions?page=7");
    expect(await screen.findByText("Nothing on this page")).toBeInTheDocument();
    expect(screen.queryByText("No actions match these filters.")).not.toBeInTheDocument();
  });
});
