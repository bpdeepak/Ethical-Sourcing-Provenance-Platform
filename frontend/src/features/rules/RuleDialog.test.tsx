import { focusManager } from "@tanstack/react-query";
import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ruleTypes } from "@/test/complianceFixtures";
import { conflict, hold, stubRules } from "@/test/ruleStub";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

async function open(button: string) {
  const user = userEvent.setup();
  openAs(current, { roles: ["officer"] }, "/rules");
  const opener = await screen.findByRole("button", { name: button });
  await waitFor(() => expect(opener).toBeEnabled());
  await user.click(opener);
  const dialog = within(screen.getByRole("dialog"));
  const field = (name: string) => dialog.getByRole("spinbutton", { name });
  const name = () => dialog.getByRole("textbox", { name: "Name" });
  const choose = (label: string, option: string) =>
    user.selectOptions(dialog.getByRole("combobox", { name: label }), option);
  const submit = () => user.click(dialog.getByRole("button", { name: /^(Create|Save) rule$/ }));
  return { user, dialog, field, name, choose, submit };
}

const closed = () => waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());

describe("RuleDialog", () => {
  it("buildsTheFieldsFromTheChosenType", async () => {
    stubRules([]);
    const { dialog, field, choose } = await open("Create rule");
    expect(dialog.queryByRole("spinbutton")).not.toBeInTheDocument();

    await choose("Type", "Yield exceeded");
    expect(field("Tolerance")).toHaveValue(5);
    expect(field("Tolerance")).toHaveAttribute("min", "0");
    expect(field("Tolerance")).toHaveAttribute("max", "100");
    expect(field("Tolerance")).toHaveAccessibleDescription("% From 0 to 100. The default is 5.");
    expect(dialog.getByText(/lowers the supplier's trust score/)).toBeInTheDocument();

    await choose("Type", "Trust score below");
    expect(field("Threshold")).toHaveValue(null);
    expect(dialog.getByText(/does not lower the supplier's trust score/)).toBeInTheDocument();

    await choose("Type", "Supplier banned");
    expect(dialog.queryByRole("spinbutton")).not.toBeInTheDocument();
  });

  it.each(["", "101", "-1", "2.5"])("blocksAThresholdOf %j", async (value) => {
    const state = stubRules([]);
    const { user, dialog, field, name, choose, submit } = await open("Create rule");
    await choose("Type", "Trust score below");
    await user.type(name(), "Low trust");
    if (value) await user.type(field("Threshold"), value);
    await submit();
    expect(dialog.getByText("Enter a whole number from 0 to 100.")).toBeInTheDocument();
    expect(field("Threshold")).toBeInvalid();
    expect(state.writes).toEqual([]);
  });

  it("asksForATypeAndAName", async () => {
    const state = stubRules([]);
    const { dialog, submit } = await open("Create rule");
    await submit();
    expect(dialog.getByText("Choose a type.")).toBeInTheDocument();
    expect(dialog.getByText("Give a name of 1 to 120 characters.")).toBeInTheDocument();
    expect(state.writes).toEqual([]);
  });

  it("createsWithNumericParams", async () => {
    const state = stubRules([]);
    const { user, field, name, choose, submit } = await open("Create rule");
    await choose("Type", "Trust score below");
    await choose("Severity", "Critical");
    await user.type(name(), " Low trust ");
    await user.type(field("Threshold"), "40");
    await submit();
    await closed();
    expect(state.writes[0]!.body).toEqual({
      name: "Low trust",
      type: "TRUST_SCORE_BELOW",
      severity: "CRITICAL",
      params: { threshold: 40 },
    });
    expect(await screen.findByRole("button", { name: "Edit Low trust" })).toBeInTheDocument();
  });

  it("leavesOutAnEmptyOptionalParameter", async () => {
    const state = stubRules([]);
    const { user, field, name, choose, submit } = await open("Create rule");
    await choose("Type", "Yield exceeded");
    await user.type(name(), "Yield");
    await user.clear(field("Tolerance"));
    await submit();
    await closed();
    expect(state.writes[0]!.body).toMatchObject({ params: {} });
  });

  it("editKeepsTheTypeAndSendsTheVersion", async () => {
    const state = stubRules([{ version: 7, enabled: false }]);
    const { user, dialog, field, submit } = await open("Edit Yield tolerance");
    expect(dialog.queryByRole("combobox", { name: "Type" })).not.toBeInTheDocument();
    expect(dialog.getByText("Yield exceeded")).toBeInTheDocument();
    expect(dialog.getByText("Changes apply to new events only.")).toBeInTheDocument();
    await user.clear(field("Tolerance"));
    await user.type(field("Tolerance"), "7.5");
    await submit();
    await closed();
    expect(state.writes[0]!.body).toEqual({
      name: "Yield tolerance",
      severity: "HIGH",
      params: { tolerancePercent: 7.5 },
      enabled: false,
      version: 7,
    });
  });

  it("blocksSavingAParameterItCannotEdit", async () => {
    const served = [
      {
        ...ruleTypes[0]!,
        paramsSchema: { type: "object", properties: { materialCodes: { type: "array" } } },
      },
    ];
    stubRules([{ params: { materialCodes: ["COTTON"] } }], { served });
    const { dialog } = await open("Edit Yield tolerance");
    expect(dialog.getByText(/Material codes cannot be edited here/)).toBeInTheDocument();
    expect(dialog.getByRole("button", { name: "Save rule" })).toBeDisabled();
  });

  it("aStaleSaveKeepsTheFormAndReloads", async () => {
    let stale = true;
    const state = stubRules([{}], {
      write: () =>
        stale
          ? HttpResponse.json({ title: "Rule changed", status: 409 }, { status: 409 })
          : undefined,
    });
    const { user, dialog, name, submit } = await open("Edit Yield tolerance");
    await user.clear(name());
    await user.type(name(), "My name");
    await submit();
    expect(await dialog.findByRole("alert")).toHaveTextContent("Rule changed");
    expect(name()).toHaveValue("My name");

    stale = false;
    state.rules = [{ ...state.rules[0]!, severity: "LOW", version: 3 }];
    await user.click(dialog.getByRole("button", { name: "Reload the rule" }));
    await waitFor(() => expect(dialog.queryByRole("alert")).not.toBeInTheDocument());
    expect(name()).toHaveValue("My name");
    // What was not edited follows the other officer's change.
    expect(dialog.getByRole("status")).toHaveTextContent("Severity is now Low.");
    expect(dialog.getByRole("combobox", { name: "Severity" })).toHaveValue("LOW");
    await submit();
    await closed();
    expect(state.writes[1]!.body).toMatchObject({ name: "My name", severity: "LOW", version: 3 });
  });

  it("aRefetchWhileOpenDoesNotSlipInTheNewerVersion", async () => {
    const state = stubRules([{ version: 1 }]);
    const { submit } = await open("Edit Yield tolerance");
    state.rules = [{ ...state.rules[0]!, name: "Theirs", version: 2 }];
    focusManager.setFocused(false);
    focusManager.setFocused(true);
    // The page behind the dialog has the colleague's rule by now.
    await screen.findByText("Theirs", { selector: "span" });
    await submit();
    await closed();
    expect(state.writes[0]!.body).toMatchObject({ name: "Yield tolerance", version: 1 });
  });

  it("theReloadShowsWhatTheColleagueChanged", async () => {
    let stale = true;
    const state = stubRules([{ version: 1 }], { write: () => (stale ? conflict() : undefined) });
    const { user, dialog, field, submit } = await open("Edit Yield tolerance");
    await user.clear(field("Tolerance"));
    await user.type(field("Tolerance"), "7");
    await submit();
    await dialog.findByRole("alert");

    stale = false;
    state.rules = [
      {
        ...state.rules[0]!,
        name: "Theirs",
        params: { tolerancePercent: 10 },
        enabled: false,
        version: 2,
      },
    ];
    const notice = dialog.getByRole("status");
    expect(notice).toBeEmptyDOMElement();
    await user.click(dialog.getByRole("button", { name: "Reload the rule" }));
    await waitFor(() =>
      expect(notice).toHaveTextContent("Tolerance is now 10 %. You entered 7 %."),
    );
    expect(notice).toHaveTextContent("Name is now “Theirs”.");
    expect(notice).toHaveTextContent("The rule is now disabled.");
    expect(notice).not.toHaveTextContent("Severity");
    expect(field("Tolerance")).toHaveValue(7);
    await submit();
    await closed();
    expect(state.writes[1]!.body).toEqual({
      name: "Theirs",
      severity: "HIGH",
      params: { tolerancePercent: 7 },
      enabled: false,
      version: 2,
    });
  });

  it("saysSoWhenTheReloadFails", async () => {
    const state = stubRules([{}], { write: conflict });
    const { user, dialog, submit } = await open("Edit Yield tolerance");
    await submit();
    await dialog.findByRole("alert");
    server.use(
      http.get("*/api/compliance/rules", () =>
        HttpResponse.json({ title: "Rules unavailable", status: 503 }, { status: 503 }),
      ),
    );
    await user.click(dialog.getByRole("button", { name: "Reload the rule" }));
    expect(await dialog.findByText("Rules unavailable")).toBeInTheDocument();
    expect(dialog.getByRole("button", { name: "Reload the rule" })).toBeEnabled();
    expect(state.writes).toHaveLength(1);
  });

  it("disablesSaveWhileSaving", async () => {
    const held = hold();
    stubRules([{}], { write: held.write });
    const { dialog, submit } = await open("Edit Yield tolerance");
    await submit();
    const save = dialog.getByRole("button", { name: "Save rule" });
    await waitFor(() => expect(save).toBeDisabled());
    held.release();
    await closed();
  });

  it("disablesSaveWhileReloading", async () => {
    const held = hold();
    const state = stubRules([{}], { write: conflict });
    const { user, dialog, submit } = await open("Edit Yield tolerance");
    await submit();
    await dialog.findByRole("alert");
    server.use(
      http.get("*/api/compliance/rules", async () => {
        await held.write();
        return HttpResponse.json(state.rules);
      }),
    );
    await user.click(dialog.getByRole("button", { name: "Reload the rule" }));
    const save = dialog.getByRole("button", { name: "Save rule" });
    expect(save).toBeDisabled();
    held.release();
    await waitFor(() => expect(save).toBeEnabled());
  });
});
