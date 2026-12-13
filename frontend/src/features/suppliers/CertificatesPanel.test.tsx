import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { renderWithClient } from "@/test/renderWithClient";
import { server } from "@/test/setup";
import { certificate, problem } from "@/test/supplierFixtures";
import { CertificatesPanel } from "./CertificatesPanel";

const certs = [
  certificate({ id: "c1", certificateNumber: "V-1", status: "VERIFIED" }),
  certificate({ id: "c2", certificateNumber: "S-1", status: "PENDING_VERIFICATION" }),
  certificate({ id: "c3", certificateNumber: "E-1", status: "EXPIRED" }),
  certificate({
    id: "c4",
    certificateNumber: "R-1",
    status: "REJECTED",
    rejectionReason: "The number does not match the issuer's register",
  }),
];

const serve = () =>
  server.use(http.get("*/api/suppliers/SUP-003/certificates", () => HttpResponse.json(certs)));

describe("CertificatesPanel", () => {
  it("certificateStatesReadWithoutColour", async () => {
    serve();
    renderWithClient(<CertificatesPanel supplierId="SUP-003" canReview={false} />);
    const expected: Array<[string, string]> = [
      ["V-1", "Verified"],
      ["S-1", "Submitted"],
      ["E-1", "Expired"],
      ["R-1", "Rejected"],
    ];
    for (const [number, word] of expected) {
      const row = (await screen.findByText(number)).closest("tr")!;
      const badge = within(row).getByText(word).parentElement!;
      expect(badge.querySelector("svg")).not.toBeNull();
    }
    expect(screen.getByText("The number does not match the issuer's register")).toBeVisible();
  });

  it("reviewerVerifiesAndRejectsWithReason", async () => {
    serve();
    const calls: string[] = [];
    server.use(
      http.post("*/api/suppliers/SUP-003/certificates/c2/verify", () => {
        calls.push("verify");
        return HttpResponse.json(certs[1]);
      }),
      http.post("*/api/suppliers/SUP-003/certificates/c2/reject", async ({ request }) => {
        calls.push(JSON.stringify(await request.json()));
        return HttpResponse.json(certs[1]);
      }),
    );
    const user = userEvent.setup();
    renderWithClient(<CertificatesPanel supplierId="SUP-003" canReview />);
    await screen.findByText("S-1");
    // Only the submitted certificate is reviewable.
    expect(screen.getAllByRole("button", { name: "Verify" })).toHaveLength(1);
    await user.click(screen.getByRole("button", { name: "Verify" }));
    await waitFor(() => expect(calls).toEqual(["verify"]));

    await user.click(screen.getByRole("button", { name: "Reject" }));
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("Give a reason of 1 to 500 characters")).toBeInTheDocument();
    await user.type(screen.getByLabelText("Reason"), "Number not in register");
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    await waitFor(() => expect(calls[1]).toBe('{"reason":"Number not in register"}'));
  });

  it("otherErrorKeepsDialogAndReasonThenCancelClearsIt", async () => {
    serve();
    server.use(
      http.post("*/api/suppliers/SUP-003/certificates/c2/reject", () =>
        problem(422, "Unprocessable", "Certificate cannot be rejected right now"),
      ),
    );
    const user = userEvent.setup();
    renderWithClient(<CertificatesPanel supplierId="SUP-003" canReview />);
    await screen.findByText("S-1");
    await user.click(screen.getByRole("button", { name: "Reject" }));
    await user.type(screen.getByLabelText("Reason"), "Number not in register");
    await user.click(screen.getByRole("button", { name: "Confirm" }));
    expect(await screen.findByText("Certificate cannot be rejected right now")).toBeVisible();
    expect(screen.getByLabelText("Reason")).toHaveValue("Number not in register");

    await user.click(screen.getByRole("button", { name: "Cancel" }));
    expect(screen.queryByText("Certificate cannot be rejected right now")).not.toBeInTheDocument();
  });

  it("readOnlyShowsNoReviewButtons", async () => {
    serve();
    renderWithClient(<CertificatesPanel supplierId="SUP-003" canReview={false} />);
    await screen.findByText("S-1");
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});
