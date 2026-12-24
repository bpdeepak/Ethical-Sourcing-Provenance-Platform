import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { directory, problem } from "@/test/auditStub";
import { audit } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { renderWithClient } from "@/test/renderWithClient";
import { server } from "@/test/setup";
import { ScheduleAuditDialog } from "./ScheduleAuditDialog";

const auditors = [{ id: "u-9", username: "vik", displayName: "Vikram Iyer" }];

function stub(list: () => Response = () => HttpResponse.json(auditors), refuse?: () => Response) {
  const writes: unknown[] = [];
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json(directory)),
    http.get("*/api/compliance/auditors", list),
    http.post("*/api/compliance/audits", async ({ request }) => {
      writes.push(await request.json());
      return refuse?.() ?? HttpResponse.json(audit(), { status: 201 });
    }),
  );
  return writes;
}

const choose = async (user: ReturnType<typeof userEvent.setup>, label: string, option: string) => {
  await screen.findByRole("option", { name: option });
  await user.selectOptions(screen.getByRole("combobox", { name: label }), option);
};

async function fill(user: ReturnType<typeof userEvent.setup>, standard: string) {
  await user.type(screen.getByRole("textbox", { name: "Standard" }), standard);
  await user.type(screen.getByRole("textbox", { name: "Scope" }), "Spinning floor");
  await choose(user, "Auditor", "Vikram Iyer");
  await user.type(screen.getByLabelText("Due date"), "2027-01-15");
}

const submit = () => screen.getByRole("button", { name: "Schedule" });

describe("ScheduleAuditDialog", () => {
  it("schedulesFromTheDirectoryAndAuditorList", async () => {
    const writes = stub();
    const onClose = vi.fn();
    const user = userEvent.setup();
    renderWithClient(<ScheduleAuditDialog onClose={onClose} />);
    await choose(user, "Supplier", "Kaveri Mills");
    await choose(user, "Site (optional)", "Kaveri Spinning Mill");
    await fill(user, "sa8000");
    await user.click(submit());
    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(writes).toEqual([
      {
        supplierId: "SUP-002",
        siteId: uuid(8),
        standard: "SA8000",
        scope: "Spinning floor",
        auditorId: "u-9",
        dueDate: "2027-01-15",
      },
    ]);
  });

  it("checksTheStandardAndShowsA422WithoutLosingInput", async () => {
    const writes = stub(undefined, () =>
      problem(422, "Validation failed", "dueDate must be today or later"),
    );
    const user = userEvent.setup();
    renderWithClient(<ScheduleAuditDialog supplierId="SUP-002" onClose={vi.fn()} />);
    expect(screen.queryByRole("combobox", { name: "Supplier" })).not.toBeInTheDocument();
    await fill(user, "iso 9001");
    await user.click(submit());
    expect(screen.getByText(/Use 2 to 32 letters, digits or underscores/)).toBeInTheDocument();
    expect(writes).toEqual([]);

    await user.clear(screen.getByRole("textbox", { name: "Standard" }));
    await user.type(screen.getByRole("textbox", { name: "Standard" }), "gots");
    await user.click(submit());
    expect(await screen.findByRole("alert")).toHaveTextContent("dueDate must be today or later");
    expect(screen.getByRole("textbox", { name: "Scope" })).toHaveValue("Spinning floor");
  });

  it.each([
    ["noAuditors", () => HttpResponse.json([]), "There are no auditors to assign."],
    ["a503", () => problem(503, "Unavailable", "Keycloak is down"), "Keycloak is down"],
  ])("%sSaysSoAndOffersARetry", async (_, list, text) => {
    let calls = 0;
    stub(() => (calls++ === 0 ? list() : HttpResponse.json(auditors)));
    const user = userEvent.setup();
    renderWithClient(<ScheduleAuditDialog onClose={vi.fn()} />);
    const dialog = screen.getByRole("dialog");
    expect(await within(dialog).findByText(text)).toBeInTheDocument();
    await user.click(within(dialog).getByRole("button", { name: "Retry" }));
    expect(await screen.findByRole("option", { name: "Vikram Iyer" })).toBeInTheDocument();
  });
});
