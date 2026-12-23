import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { auditStub, finding, refocus } from "@/test/auditStub";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const open = () => openAs(current, { roles: ["auditor"] }, `/audits/${uuid(3)}`);
const radio = (name: RegExp) => screen.getByRole("radio", { name });
const close = () => screen.getByRole("button", { name: "Close audit" });

describe("CloseAudit", () => {
  it("criticalFindingBlocksPassed", async () => {
    auditStub({ status: "IN_PROGRESS", findings: [finding()] });
    open();
    await screen.findByRole("button", { name: "Close audit" });
    expect(radio(/Passed/)).toBeDisabled();
    expect(radio(/Passed/)).toHaveAccessibleDescription(
      "Not available: an audit with a critical finding cannot pass.",
    );
    expect(radio(/Failed/)).not.toBeChecked();
  });

  it("asksForAnOutcomeAndSummaryThenConfirms", async () => {
    const state = auditStub({ status: "IN_PROGRESS" });
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("button", { name: "Close audit" }));
    expect(screen.getByText("Choose an outcome.")).toBeInTheDocument();
    expect(screen.getByText("Write a summary first.")).toBeInTheDocument();

    await user.click(radio(/Failed/));
    await user.type(screen.getByRole("textbox", { name: "Summary" }), "Exit locked");
    await user.click(close());
    const dialog = screen.getByRole("dialog");
    expect(dialog).toHaveTextContent(
      "Closing is final. A failed audit lowers the supplier's trust score and can ban the supplier.",
    );
    expect(state.writes).toEqual([]);
    await user.click(within(dialog).getByRole("button", { name: "Close as failed" }));
    await waitFor(() => expect(screen.getByText("Closed")).toBeInTheDocument());
    expect(state.writes).toEqual([
      { op: "close", body: { outcome: "FAILED", summary: "Exit locked" } },
    ]);
    expect(screen.getByRole("region", { name: "Summary" })).toHaveTextContent("Exit locked");
  });

  it("aCriticalFindingArrivingMidConfirmationDoesNotReopenIt", async () => {
    const state = auditStub({ status: "IN_PROGRESS" });
    const user = userEvent.setup();
    open();
    await screen.findByRole("button", { name: "Close audit" });
    await user.click(radio(/Passed/));
    await user.type(screen.getByRole("textbox", { name: "Summary" }), "All good");
    await user.click(close());
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    state.audit = { ...state.audit, findings: [finding()] };
    refocus();
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    await user.click(radio(/Failed/));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});
