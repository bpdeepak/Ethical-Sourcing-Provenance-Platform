import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { action, alert, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

type Alert = ReturnType<typeof alert>;

/** Serves `state.alert`; writes are recorded and answered by `write`. */
function stub(initial: Partial<Alert>, write?: () => Response | undefined) {
  const state = { alert: alert(initial), writes: [] as { path: string; body: unknown }[] };
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/actions", () =>
      HttpResponse.json(paged([action({ action: "alert.resolve" })])),
    ),
    http.get(`*/api/compliance/alerts/${uuid(1)}`, () => HttpResponse.json(state.alert)),
    http.post(`*/api/compliance/alerts/${uuid(1)}/:op`, async ({ request, params }) => {
      const body = (await request.json()) as { note?: string };
      state.writes.push({ path: String(params.op), body });
      const refused = write?.();
      if (refused) return refused;
      const status = (
        { acknowledge: "ACKNOWLEDGED", resolve: "RESOLVED", dismiss: "DISMISSED" } as const
      )[params.op as "resolve"];
      state.alert = { ...state.alert, status, note: body.note, version: state.alert.version + 1 };
      return HttpResponse.json(state.alert);
    }),
  );
  return state;
}

const openAlert = () => openAs(current, { roles: ["officer"] }, `/alerts/${uuid(1)}`);
const button = (name: string) => screen.queryByRole("button", { name });
const noteBox = () => screen.getByRole("textbox", { name: "Note" });

describe("AlertDetailPage", () => {
  it("showsWhoWasRaisedAgainstWhenAndTheHistory", async () => {
    stub({});
    openAlert();
    await screen.findByRole("heading", { name: "Yield exceeded at SUP-002" });
    expect(screen.getByRole("link", { name: /Kaveri Mills/ })).toHaveAttribute(
      "href",
      "/suppliers/SUP-002",
    );
    const history = screen.getByRole("region", { name: "History" });
    await within(history).findByText("Resolved");
    const rows = within(history).getAllByRole("listitem");
    expect(rows).toHaveLength(2);
    expect(rows[1]).toHaveTextContent("Alert raised");
  });

  it("acknowledgeSendsTheLoadedVersionWithoutANote", async () => {
    const state = stub({ version: 3 });
    const user = userEvent.setup();
    openAlert();
    await user.click(await screen.findByRole("button", { name: "Acknowledge" }));
    await waitFor(() => expect(button("Acknowledge")).not.toBeInTheDocument());
    expect(state.writes).toEqual([{ path: "acknowledge", body: { version: 3 } }]);
    expect(button("Resolve")).toBeInTheDocument();
    expect(button("Dismiss")).toBeInTheDocument();
  });

  it.each([
    ["Resolve", "resolve", "Resolved"],
    ["Dismiss", "dismiss", "Dismissed"],
  ])("%sNeedsANoteAndThenShowsIt", async (name, path, word) => {
    const state = stub({ status: "ACKNOWLEDGED", version: 1 });
    const user = userEvent.setup();
    openAlert();
    await user.click(await screen.findByRole("button", { name }));
    expect(screen.getByText("Write a note first.")).toBeInTheDocument();
    expect(state.writes).toEqual([]);

    await user.type(noteBox(), "  Weighed again  ");
    await user.click(screen.getByRole("button", { name }));
    await waitFor(() => expect(button(name)).not.toBeInTheDocument());
    expect(state.writes).toEqual([{ path, body: { version: 1, note: "Weighed again" } }]);
    expect(screen.getByText("Weighed again")).toBeInTheDocument();
    // The history also says it, so look at the badge under the title.
    const header = screen.getByRole("heading", { level: 1 }).parentElement as HTMLElement;
    expect(within(header).getByText(word)).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
  });

  it("finishedAlertOffersNothingAndShowsTheNote", async () => {
    stub({ status: "DISMISSED", note: "Scale was wrong" });
    openAlert();
    expect(await screen.findByText("Scale was wrong")).toBeInTheDocument();
    for (const name of ["Acknowledge", "Resolve", "Dismiss"]) {
      expect(button(name)).not.toBeInTheDocument();
    }
  });

  it("staleVersionKeepsNote", async () => {
    let stale = true;
    const state = stub({ version: 0 }, () =>
      stale
        ? HttpResponse.json(
            { title: "Conflict", detail: "The alert changed" },
            { status: 409, headers: { "content-type": "application/problem+json" } },
          )
        : undefined,
    );
    const user = userEvent.setup();
    openAlert();
    await user.type(await screen.findByRole("textbox", { name: "Note" }), "Weighed again");
    await user.click(screen.getByRole("button", { name: "Resolve" }));
    expect(await screen.findByText("The alert changed")).toBeInTheDocument();
    expect(noteBox()).toHaveValue("Weighed again");

    stale = false;
    state.alert = { ...state.alert, status: "ACKNOWLEDGED", version: 4 };
    await user.click(screen.getByRole("button", { name: "Reload the alert" }));
    await waitFor(() => expect(button("Acknowledge")).not.toBeInTheDocument());
    expect(screen.queryByText("The alert changed")).not.toBeInTheDocument();
    expect(noteBox()).toHaveValue("Weighed again");

    await user.click(screen.getByRole("button", { name: "Resolve" }));
    await waitFor(() => expect(state.writes).toHaveLength(2));
    expect(state.writes[1]?.body).toEqual({ version: 4, note: "Weighed again" });
  });

  it("keepsAnUnsentNoteWhenSomeoneElseFinishedTheAlert", async () => {
    const state = stub({}, () => HttpResponse.json({ title: "Conflict" }, { status: 409 }));
    const user = userEvent.setup();
    openAlert();
    await user.type(await screen.findByRole("textbox", { name: "Note" }), "My finding");
    await user.click(screen.getByRole("button", { name: "Resolve" }));
    state.alert = { ...state.alert, status: "DISMISSED", note: "Theirs", version: 1 };
    await user.click(await screen.findByRole("button", { name: "Reload the alert" }));
    expect(await screen.findByText("Theirs")).toBeInTheDocument();
    expect(screen.getByText("My finding")).toBeInTheDocument();
  });
});
