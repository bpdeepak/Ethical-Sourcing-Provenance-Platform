import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { uuid } from "@/test/fixtures";
import { hold, stubRules } from "@/test/ruleStub";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const openRules = () => openAs(current, { roles: ["officer"] }, "/rules");
const row = async (name: string) =>
  (await screen.findByText(name, { selector: "span" })).closest("tr")!;

describe("RulesPage", () => {
  it("listsSeverityLimitAndStatus", async () => {
    stubRules([
      { name: "Yield tolerance" },
      { name: "Banned", type: "SUPPLIER_BANNED", params: {}, enabled: false },
    ]);
    openRules();
    const first = await row("Yield tolerance");
    await waitFor(() => expect(first).toHaveTextContent("Tolerance 5 %"));
    expect(first).toHaveTextContent("High");
    expect(first).toHaveTextContent("Enabled");
    const second = await row("Banned");
    expect(second).toHaveTextContent("None");
    expect(second).toHaveTextContent("Disabled");
  });

  it.each([
    [true, "Disable", "Enable"],
    [false, "Enable", "Disable"],
  ])("togglingKeepsTheRestOfTheRule (enabled %s)", async (enabled, action, next) => {
    const state = stubRules([{ severity: "LOW", version: 4, enabled }]);
    const user = userEvent.setup();
    openRules();
    await user.click(await screen.findByRole("button", { name: `${action} Yield tolerance` }));
    await screen.findByRole("button", { name: `${next} Yield tolerance` });
    expect(state.writes).toEqual([
      {
        method: "PUT",
        path: `/api/compliance/rules/${uuid(20)}`,
        body: {
          name: "Yield tolerance",
          severity: "LOW",
          params: { tolerancePercent: 5 },
          enabled: !enabled,
          version: 4,
        },
      },
    ]);
  });

  it("aStaleToggleOffersAReload", async () => {
    const state = stubRules([{}], {
      write: () => HttpResponse.json({ title: "Rule changed", status: 409 }, { status: 409 }),
    });
    const user = userEvent.setup();
    openRules();
    await user.click(await screen.findByRole("button", { name: "Disable Yield tolerance" }));
    const alert = await screen.findByRole("alert");
    expect(alert).toHaveTextContent("Rule changed");
    state.rules = [{ ...state.rules[0]!, name: "Renamed", version: 1 }];
    await user.click(screen.getByRole("button", { name: "Reload the rules" }));
    expect(
      within(await row("Renamed")).getByRole("button", { name: "Edit Renamed" }),
    ).toBeEnabled();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("disablesTheToggleWhileSaving", async () => {
    const held = hold();
    stubRules([{}], { write: held.write });
    const user = userEvent.setup();
    openRules();
    const toggle = await screen.findByRole("button", { name: "Disable Yield tolerance" });
    await user.click(toggle);
    await waitFor(() => expect(toggle).toBeDisabled());
    held.release();
    await screen.findByRole("button", { name: "Enable Yield tolerance" });
  });

  it.each(["auditor", "supplier"] as const)("refusesA %s", async (role) => {
    stubRules();
    openAs(current, { roles: [role] }, "/rules");
    expect(await screen.findByRole("heading", { name: "No access" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Create rule" })).not.toBeInTheDocument();
  });
});
