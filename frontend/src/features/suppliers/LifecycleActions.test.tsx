import { QueryClient, QueryClientProvider, useQuery } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { problem, supplier } from "@/test/supplierFixtures";
import { LifecycleActions } from "./LifecycleActions";
import { allowedTransitions } from "./model";

function Probe() {
  useQuery({
    queryKey: ["supplier", "SUP-003"],
    queryFn: async () => (await fetch("/api/suppliers/SUP-003")).json(),
  });
  return null;
}

function setup(status: "PENDING" | "APPROVED" | "REJECTED" | "BANNED") {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <Probe />
      <LifecycleActions supplierId="SUP-003" status={status} />
    </QueryClientProvider>,
  );
}

const names = () => screen.queryAllByRole("button").map((b) => b.textContent);

describe("LifecycleActions", () => {
  it.each([
    ["PENDING", ["approve", "reject"], ["Approve", "Reject"]],
    ["APPROVED", ["ban"], ["Ban supplier"]],
    ["BANNED", ["reinstate"], ["Reinstate"]],
    ["REJECTED", [], []],
  ] as const)("showsOnlyAllowedTransitions %s", (status, transitions, buttons) => {
    expect(allowedTransitions(status)).toEqual(transitions);
    setup(status);
    expect(names()).toEqual(buttons);
  });

  it.each([
    ["PENDING", "Reject", "reject"],
    ["APPROVED", "Ban supplier", "ban"],
    ["BANNED", "Reinstate", "reinstate"],
  ] as const)("reasonRequiredForRejectBanReinstate %s", async (status, label, path) => {
    server.use(http.get("*/api/suppliers/SUP-003", () => HttpResponse.json(supplier())));
    const bodies: unknown[] = [];
    server.use(
      http.post(`*/api/suppliers/SUP-003/${path}`, async ({ request }) => {
        bodies.push(await request.json());
        return HttpResponse.json(supplier());
      }),
    );
    const user = userEvent.setup();
    setup(status);
    await user.click(screen.getByRole("button", { name: label }));
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("Give a reason of 1 to 500 characters")).toBeInTheDocument();
    expect(bodies).toEqual([]);

    await user.type(screen.getByLabelText("Reason"), "Audit found forced overtime");
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    await waitFor(() => expect(bodies).toEqual([{ reason: "Audit found forced overtime" }]));
  });

  it("otherErrorKeepsDialogAndReason", async () => {
    server.use(
      http.get("*/api/suppliers/SUP-003", () => HttpResponse.json(supplier())),
      http.post("*/api/suppliers/SUP-003/ban", () =>
        problem(422, "Unprocessable", "Supplier cannot be banned right now"),
      ),
    );
    const user = userEvent.setup();
    setup("APPROVED");
    await user.click(screen.getByRole("button", { name: "Ban supplier" }));
    await user.type(screen.getByLabelText("Reason"), "Forced overtime");
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("Supplier cannot be banned right now")).toBeInTheDocument();
    expect(screen.getByLabelText("Reason")).toHaveValue("Forced overtime");

    await user.click(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.queryByText("Supplier cannot be banned right now")).not.toBeInTheDocument();
  });

  it("conflictFromRaceShowsInline", async () => {
    let reads = 0;
    server.use(
      http.get("*/api/suppliers/SUP-003", () => {
        reads += 1;
        return HttpResponse.json(supplier());
      }),
      http.post("*/api/suppliers/SUP-003/approve", () =>
        problem(409, "Conflict", "Cannot move supplier SUP-003 from APPROVED to APPROVED"),
      ),
    );
    const user = userEvent.setup();
    setup("PENDING");
    await waitFor(() => expect(reads).toBe(1));
    await user.click(screen.getByRole("button", { name: "Approve" }));
    expect(
      await screen.findByText("Cannot move supplier SUP-003 from APPROVED to APPROVED"),
    ).toBeInTheDocument();
    await waitFor(() => expect(reads).toBe(2));
  });
});
