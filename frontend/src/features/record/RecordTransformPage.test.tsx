import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { problem, refocus } from "@/test/auditStub";
import { asset, assetPage, uuid, writeResult } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";
import { supplier } from "@/test/supplierFixtures";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const site = uuid(901);
const held = [
  asset(1),
  asset(2),
  asset(3, { quantity: 250, status: "IN_TRANSIT", consignedTo: "SUP-003" }),
  asset(4, { material: "YARN", quantity: 900, status: "CONSUMED" }),
  asset(5, { holderSupplierId: "SUP-009", quantity: 77 }),
];

function stubReads() {
  server.use(
    http.get("*/api/suppliers/SUP-002", () =>
      HttpResponse.json(
        supplier({
          id: "SUP-002",
          sites: [
            { id: site, name: "Deccan Spinning Mill", kind: "MILL", latitude: 1, longitude: 2 },
          ],
        }),
      ),
    ),
    http.get("*/api/provenance/assets", () => HttpResponse.json(assetPage(held))),
  );
}

async function openForm() {
  stubReads();
  openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/transform");
  await screen.findByRole("checkbox", { name: /00000001/ });
  return userEvent.setup();
}

const pick = (id: string) => screen.getByRole("checkbox", { name: new RegExp(id) });

async function fillOutput(
  user: ReturnType<typeof userEvent.setup>,
  row: number,
  m: string,
  q: string,
) {
  const material = screen.getAllByLabelText("Material")[row]!;
  await user.clear(material);
  await user.type(material, m);
  const qty = screen.getAllByLabelText("Quantity")[row]!;
  await user.clear(qty);
  await user.type(qty, q);
}

async function fillValid(user: ReturnType<typeof userEvent.setup>) {
  await user.click(pick("00000001"));
  await user.click(pick("00000002"));
  await user.selectOptions(screen.getByLabelText("Site"), site);
  await fillOutput(user, 0, "YARN", "900");
}

describe("RecordTransformPage", () => {
  it("onlyHeldActiveAssetsAreSelectable", async () => {
    await openForm();
    expect(pick("00000001")).toBeEnabled();
    expect(pick("00000002")).toBeEnabled();
    expect(pick("00000003")).toBeDisabled();
    expect(pick("00000004")).toBeDisabled();
    expect(screen.queryByRole("checkbox", { name: /00000005/ })).not.toBeInTheDocument();
    const inTransit = pick("00000003").closest("[data-pick]") as HTMLElement;
    expect(within(inTransit).getByText("In transit")).toBeInTheDocument();
    const consumed = pick("00000004").closest("[data-pick]") as HTMLElement;
    expect(within(consumed).getByText("Consumed")).toBeInTheDocument();
  });

  it("atMostFiveOutputMaterials", async () => {
    const user = await openForm();
    const add = () => screen.getByRole("button", { name: "Add output" });
    for (const [i, m] of ["YARN", "FABRIC", "WASTE", "SCRAP", "DYE"].entries()) {
      if (i > 0) await user.click(add());
      await fillOutput(user, i, m, "1");
    }
    expect(add()).toBeDisabled();
    expect(screen.getByText("Up to 5 different materials per transformation")).toBeVisible();
    expect(add()).toHaveAccessibleDescription("Up to 5 different materials per transformation");
  });

  it("previewTotalsMatchInputs", async () => {
    const user = await openForm();
    await user.click(pick("00000001"));
    await user.click(pick("00000002"));
    await fillOutput(user, 0, "YARN", "900");
    await user.click(screen.getByRole("button", { name: "Add output" }));
    await fillOutput(user, 1, "COTTON", "40");
    const preview = screen.getByRole("region", { name: "Preview" });
    expect(preview).toHaveTextContent("1,000 kg in");
    expect(preview).toHaveTextContent("940 kg out");
    await user.click(pick("00000002"));
    expect(preview).toHaveTextContent("500 kg in");
  });

  it("ineligibleShowsReasonsAndKeepsInput", async () => {
    const bodies: { requestId: string }[] = [];
    server.use(
      http.post("*/api/provenance/transformations", async ({ request }) => {
        bodies.push((await request.json()) as { requestId: string });
        return HttpResponse.json(
          {
            type: "https://errors.ethicalsource.dev/compliance-violation",
            title: "Unprocessable Content",
            status: 422,
            detail: "Not eligible: NO_VALID_CERTIFICATE_FOR_MATERIAL",
            reasons: ["NO_VALID_CERTIFICATE_FOR_MATERIAL", "SOMETHING_NEW"],
          },
          { status: 422, headers: { "content-type": "application/problem+json" } },
        );
      }),
    );
    const user = await openForm();
    await fillValid(user);
    await user.click(screen.getByRole("button", { name: "Record transformation" }));
    expect(await screen.findByText("No valid certificate for YARN")).toBeVisible();
    expect(screen.getByText("SOMETHING_NEW")).toBeVisible();
    expect(pick("00000001")).toBeChecked();
    expect(pick("00000002")).toBeChecked();
    expect(screen.getByLabelText("Site")).toHaveValue(site);
    expect(screen.getAllByLabelText("Material")[0]).toHaveValue("YARN");
    expect(screen.getAllByLabelText("Quantity")[0]).toHaveValue("900");
    expect(screen.getByRole("button", { name: "Record transformation" })).toBeEnabled();
    await user.click(screen.getByRole("button", { name: "Record transformation" }));
    await waitFor(() => expect(bodies).toHaveLength(2));
    expect(bodies[1]!.requestId).toBe(bodies[0]!.requestId);
  });

  it("supplierDownShowsRetryAndKeepsRequestId", async () => {
    const bodies: { requestId: string }[] = [];
    let call = 0;
    server.use(
      http.post("*/api/provenance/transformations", async ({ request }) => {
        bodies.push((await request.json()) as { requestId: string });
        call += 1;
        if (call > 1) return HttpResponse.json(writeResult({ assets: [] }));
        return HttpResponse.json(
          {
            type: "https://errors.ethicalsource.dev/supplier-unavailable",
            title: "Service Unavailable",
            status: 503,
          },
          {
            status: 503,
            headers: { "content-type": "application/problem+json", "retry-after": "5" },
          },
        );
      }),
    );
    const user = await openForm();
    await fillValid(user);
    await user.click(screen.getByRole("button", { name: "Record transformation" }));
    expect(await screen.findByText("Compliance check unavailable, try again in 5 s")).toBeVisible();
    expect(screen.getAllByLabelText("Quantity")[0]).toHaveValue("900");
    await user.click(screen.getByRole("button", { name: "Record transformation" }));
    expect(await screen.findByText("Transformation recorded")).toBeVisible();
    expect(bodies.map((b) => b.requestId)).toEqual([bodies[0]!.requestId, bodies[0]!.requestId]);
    expect(bodies[0]).toMatchObject({
      inputs: [uuid(1), uuid(2)],
      siteId: site,
      outputs: [{ material: "YARN", quantity: 900, unit: "kg" }],
    });
  });

  it("saysWhenOnlyTheNewestBatchesAreListed", async () => {
    server.use(
      http.get("*/api/suppliers/SUP-002", () => HttpResponse.json(supplier({ id: "SUP-002" }))),
      http.get("*/api/provenance/assets", () => HttpResponse.json(assetPage(held, 0, 100, 340))),
    );
    openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/my/transform");
    expect(await screen.findByText("Showing the newest 5 of 340")).toBeVisible();
  });

  it("keepsTheFormWhenARefreshFails", async () => {
    const user = await openForm();
    await fillValid(user);
    server.use(
      http.get("*/api/provenance/assets", () => problem(502, "Bad gateway", "Try again.")),
    );
    refocus();
    expect(await screen.findByText("Bad gateway")).toBeInTheDocument();
    expect(pick("00000001")).toBeChecked();
    expect(screen.getByLabelText("Quantity")).toHaveValue("900");
  });
});
