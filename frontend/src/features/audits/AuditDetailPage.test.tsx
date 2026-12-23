import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { auditStub, finding, problem, refocus } from "@/test/auditStub";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const open = (role: "officer" | "auditor" | "supplier", id?: string) =>
  openAs(current, { roles: [role], supplierId: "SUP-002", id }, `/audits/${uuid(3)}`);
const button = (name: string | RegExp) => screen.queryByRole("button", { name });
const heading = () => screen.findByRole("heading", { name: "SA8000 audit of Kaveri Mills" });

describe("AuditDetailPage", () => {
  it("officerCancelsWithAReasonAndSeesHistory", async () => {
    const state = auditStub({ auditorId: "u-9", siteId: uuid(8) });
    const user = userEvent.setup();
    open("officer");
    await heading();
    expect(await screen.findByText("Vikram Iyer")).toBeInTheDocument();
    expect(screen.getByText("Kaveri Spinning Mill")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "History" })).toBeInTheDocument();
    expect(button("Start audit")).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Cancel audit" }));
    const dialog = screen.getByRole("dialog");
    await user.click(within(dialog).getByRole("button", { name: "Cancel audit" }));
    expect(within(dialog).getByText("Give a reason of 1 to 500 characters")).toBeInTheDocument();
    expect(state.writes).toEqual([]);
    await user.type(within(dialog).getByRole("textbox", { name: "Reason" }), "Site closed");
    await user.click(within(dialog).getByRole("button", { name: "Cancel audit" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(state.writes).toEqual([{ op: "cancel", body: { reason: "Site closed" } }]);
    expect(await screen.findByText("Cancelled")).toBeInTheDocument();
    expect(screen.getByText("Site closed")).toBeInTheDocument();
  });

  it("officerGetsNoAuditorControlsAndAShortIdForAMissingAuditor", async () => {
    auditStub({ status: "IN_PROGRESS", auditorId: "abcdef12-0000", findings: [finding()] });
    open("officer");
    await heading();
    expect(screen.getByText("abcdef12")).toBeInTheDocument();
    expect(button("Add finding")).not.toBeInTheDocument();
    expect(button("Close audit")).not.toBeInTheDocument();
    expect(button(/^Remove finding/)).not.toBeInTheDocument();
    expect(button("Cancel audit")).toBeInTheDocument();
  });

  it("assignedAuditorStarts", async () => {
    const state = auditStub();
    const user = userEvent.setup();
    open("auditor");
    await user.click(await screen.findByRole("button", { name: "Start audit" }));
    expect(await screen.findByRole("button", { name: "Add finding" })).toBeInTheDocument();
    expect(state.writes).toEqual([{ op: "start" }]);
    expect(screen.getByText("You, Asha Rao")).toBeInTheDocument();
    expect(button("Cancel audit")).not.toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "History" })).not.toBeInTheDocument();
  });

  it("anotherAuditorCanOnlyRead", async () => {
    auditStub({ status: "IN_PROGRESS" });
    open("auditor", "u-2");
    await heading();
    expect(button("Add finding")).not.toBeInTheDocument();
    expect(button("Close audit")).not.toBeInTheDocument();
  });

  it("supplierWaitsForTheFindingsAndNeverSeesTheAuditor", async () => {
    auditStub({ status: "IN_PROGRESS", auditorId: "abcdef12-0000", findings: null });
    open("supplier");
    await heading();
    expect(screen.getByText("Findings are shown once the audit is closed.")).toBeInTheDocument();
    expect(screen.queryByText(/0 findings/)).not.toBeInTheDocument();
    expect(screen.queryByText("abcdef12")).not.toBeInTheDocument();
    expect(screen.queryByText("Auditor", { selector: "dt" })).not.toBeInTheDocument();
    expect(button("Cancel audit")).not.toBeInTheDocument();
  });

  it("supplierSeesWhyAnAuditWasCancelled", async () => {
    auditStub({ status: "CANCELLED", summary: "Site closed", findings: null });
    open("supplier");
    await heading();
    expect(screen.getByRole("region", { name: "Why it was cancelled" })).toHaveTextContent(
      "Site closed",
    );
    expect(screen.queryByRole("region", { name: "Findings" })).not.toBeInTheDocument();
  });

  it("aConflictReloadsSaysWhatChangedAndKeepsTheDraft", async () => {
    const state = auditStub({ status: "IN_PROGRESS" }, () => {
      state.audit = { ...state.audit, status: "CANCELLED", summary: "Site closed" };
      return problem(409, "Invalid transition", "Audit is CANCELLED; cannot add a finding to it");
    });
    const user = userEvent.setup();
    open("auditor");
    await user.type(await screen.findByRole("textbox", { name: "What you found" }), "Locked exit");
    await user.click(screen.getByRole("button", { name: "Add finding" }));
    expect(
      await screen.findByText("This audit changed while you were working. It is now cancelled."),
    ).toBeInTheDocument();
    expect(button("Add finding")).not.toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Not saved" })).toHaveTextContent("Locked exit");
  });

  it("aCancelRefusedBecauseTheAuditClosedKeepsTheReason", async () => {
    const state = auditStub({ status: "IN_PROGRESS" }, () => {
      state.audit = { ...state.audit, status: "CLOSED", outcome: "PASSED", summary: "All good" };
      return problem(409, "Invalid transition", "Audit is CLOSED; cannot cancel it");
    });
    const user = userEvent.setup();
    open("officer");
    await user.click(await screen.findByRole("button", { name: "Cancel audit" }));
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Site closed");
    await user.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "Cancel audit" }),
    );
    expect(
      await screen.findByText("This audit changed while you were working. It is now closed."),
    ).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Not saved" })).toHaveTextContent("Site closed");
  });

  it("aRefetchThatEndsTheWorkSaysSo", async () => {
    const state = auditStub({ status: "IN_PROGRESS" });
    const user = userEvent.setup();
    open("auditor");
    await user.type(await screen.findByRole("textbox", { name: "What you found" }), "Locked exit");
    state.audit = { ...state.audit, status: "CANCELLED", summary: "Site closed" };
    refocus();
    expect(
      await screen.findByText("This audit changed while you were working. It is now cancelled."),
    ).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Not saved" })).toHaveTextContent("Locked exit");
  });

  it("typedTextSurvivesABackgroundRefetch", async () => {
    const state = auditStub({ status: "IN_PROGRESS" });
    const user = userEvent.setup();
    open("auditor");
    await user.type(await screen.findByRole("textbox", { name: "What you found" }), "Locked exit");
    await user.type(screen.getByRole("textbox", { name: "Summary" }), "Two problems");
    state.audit = { ...state.audit, scope: "Dye house" };
    refocus();
    await screen.findByText("Dye house");
    expect(screen.getByRole("textbox", { name: "What you found" })).toHaveValue("Locked exit");
    expect(screen.getByRole("textbox", { name: "Summary" })).toHaveValue("Two problems");
    expect(screen.queryByText(/changed while you were working/)).not.toBeInTheDocument();
  });

  it("aConflictThatLeavesTheStatusDoesNotNameIt", async () => {
    auditStub({ status: "IN_PROGRESS" }, () => problem(409, "Conflict", "Someone else wrote"));
    const user = userEvent.setup();
    open("auditor");
    await user.type(await screen.findByRole("textbox", { name: "What you found" }), "Locked exit");
    await user.click(screen.getByRole("button", { name: "Add finding" }));
    expect(
      await screen.findByText("This audit changed while you were working."),
    ).toBeInTheDocument();
  });

  it("reopeningTheCancelDialogDropsTheOldError", async () => {
    auditStub({}, () => problem(500, "Server error", "Try later"));
    const user = userEvent.setup();
    open("officer");
    await user.click(await screen.findByRole("button", { name: "Cancel audit" }));
    await user.type(screen.getByRole("textbox", { name: "Reason" }), "Site closed");
    await user.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "Cancel audit" }),
    );
    expect(await screen.findByRole("alert")).toHaveTextContent("Try later");
    await user.click(screen.getByRole("button", { name: "Keep audit" }));
    await user.click(screen.getByRole("button", { name: "Cancel audit" }));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Reason" })).toHaveValue("Site closed");
  });
});
