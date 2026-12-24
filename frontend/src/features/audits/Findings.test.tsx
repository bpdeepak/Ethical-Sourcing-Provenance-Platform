import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { auditStub, finding, problem } from "@/test/auditStub";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const open = () => openAs(current, { roles: ["auditor"] }, `/audits/${uuid(3)}`);
const description = () => screen.getByRole("textbox", { name: "What you found" });

describe("Findings", () => {
  it("addsAndRemoves", async () => {
    const state = auditStub({ status: "IN_PROGRESS" });
    const user = userEvent.setup();
    open();
    await screen.findByText("No findings recorded.");
    await user.click(screen.getByRole("button", { name: "Add finding" }));
    expect(screen.getByText("Say what you found.")).toBeInTheDocument();
    expect(state.writes).toEqual([]);

    await user.selectOptions(screen.getByRole("combobox", { name: "Severity" }), "Major");
    await user.type(description(), " Long hours ");
    await user.click(screen.getByRole("button", { name: "Add finding" }));
    expect(await screen.findByText("1 finding")).toBeInTheDocument();
    expect(state.writes[0]).toEqual({
      op: "add",
      body: { category: "LABOUR", severity: "MAJOR", description: "Long hours" },
    });
    await waitFor(() => expect(description()).toHaveValue(""));

    await user.click(screen.getByRole("button", { name: "Remove finding: Long hours" }));
    expect(await screen.findByText("No findings recorded.")).toBeInTheDocument();
    expect(state.writes[1]).toEqual({ op: `remove ${uuid(10)}` });
  });

  it("aFailedAddKeepsWhatWasTyped", async () => {
    auditStub({ status: "IN_PROGRESS" }, () => problem(500, "Server error", "Try later"));
    const user = userEvent.setup();
    open();
    await user.type(await screen.findByRole("textbox", { name: "What you found" }), "Locked exit");
    await user.click(screen.getByRole("button", { name: "Add finding" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Try later");
    expect(description()).toHaveValue("Locked exit");
  });

  it("replacesTheFormAtFiftyFindings", async () => {
    const findings = Array.from({ length: 50 }, (_, i) => finding({ id: uuid(100 + i) }));
    auditStub({ status: "IN_PROGRESS", findings });
    open();
    expect(await screen.findByText(/holds 50 findings, the most it can/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add finding" })).not.toBeInTheDocument();
  });
});
