import { render, screen, within } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { alert, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia, type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";
import { Evidence } from "./Evidence";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(stubMatchMedia);

const yieldEvidence = {
  inputTotal: "1000",
  outputTotal: "1020",
  maxYield: "0.95",
  tolerancePercent: "5",
  inputUnit: "kg",
  outputUnit: "kg",
  material: "YARN",
  materialTotal: "1020",
};

type RuleType = ReturnType<typeof alert>["ruleType"];

function openWith(ruleType: RuleType, ...evidence: Record<string, unknown>[]) {
  server.use(
    http.get("*/api/suppliers/directory", () => HttpResponse.json([])),
    http.get("*/api/actions", () => HttpResponse.json(paged([]))),
    http.get(`*/api/compliance/alerts/${uuid(1)}`, () =>
      HttpResponse.json(
        alert({
          ruleType,
          violations: evidence.map((e, i) => ({
            id: uuid(10 + i),
            occurredAt: "2026-12-21T09:30:00Z",
            evidence: e,
          })),
        }),
      ),
    ),
  );
  openAs(current, { roles: ["officer"] }, `/alerts/${uuid(1)}`);
}

const madeByLink = () => screen.queryByRole("link", { name: "All batches made by this supplier" });

describe("Evidence", () => {
  const show = (evidence: Record<string, unknown>) =>
    render(<Evidence ruleType="YIELD_EXCEEDED" evidence={evidence} />).container;

  it("measuresTheOffendingMaterialAgainstItsLimit", () => {
    const container = show({ ...yieldEvidence, outputTotal: "1070" });
    expect(container).toHaveTextContent(
      "1,000 kg of inputs became 1,020 kg of yarn, 22.5 kg more than the 997.5 kg this rule allows.",
    );
    expect(container).toHaveTextContent("Reference yield, at most 0.95 kg per kg950 kg");
    expect(container).toHaveTextContent("Tolerance, 5 %47.5 kg");
    expect(container).toHaveTextContent("Recorded1,020 kg");
    expect(container).toHaveTextContent("All outputs1,070 kg");
  });

  it("comparesTheTotalOutputWhenNoMaterialIsNamed", () => {
    const { material, materialTotal, ...whole } = yieldEvidence;
    const container = show(whole);
    expect(container).toHaveTextContent(
      "1,000 kg of inputs became 1,020 kg of output, 22.5 kg more than the 997.5 kg this rule allows.",
    );
    expect(container).toHaveTextContent("Recorded1,020 kg");
    expect(container).not.toHaveTextContent("All outputs");
    expect(container).not.toHaveTextContent(material.toLowerCase());
    expect(container).not.toHaveTextContent(`materialTotal${materialTotal}`);
  });

  it("claimsNoExcessWhenAnOlderViolationLacksTheMaterialTotal", () => {
    const { materialTotal, ...older } = yieldEvidence;
    const container = show({ ...older, outputTotal: "1070" });
    expect(container).toHaveTextContent(
      "1,000 kg of inputs became 1,070 kg of output. This rule allows 997.5 kg of yarn.",
    );
    expect(container).toHaveTextContent("Recorded, all outputs1,070 kg");
    expect(container).not.toHaveTextContent("more than");
    expect(container).not.toHaveTextContent(materialTotal);
  });

  it("measuresTheExcessInTheOutputUnit", () => {
    const container = show({
      ...yieldEvidence,
      inputUnit: "m",
      outputUnit: "pcs",
      maxYield: "0.5",
    });
    expect(container).toHaveTextContent(
      "1,000 m of inputs became 1,020 pcs of yarn, 495 pcs more than the 525 pcs this rule allows.",
    );
  });

  it.each([
    [
      "TRUST_SCORE_BELOW",
      { previous: 62, now: 48, threshold: 50 },
      "The trust score fell from 62 to 48, below the threshold of 50.",
    ],
    ["SUPPLIER_BANNED", { reason: "Forged papers" }, "The supplier was banned: Forged papers"],
    [
      "CERTIFICATE_EXPIRING",
      { certificateId: uuid(7), standard: "SA8000", validTo: "2027-01-15", withinDays: 30 },
      "The SA8000 certificate 00000007 expires on 15 Jan 2027, within 30 days.",
    ],
  ] as const)("reads %s as a sentence", (ruleType, evidence, sentence) => {
    const { container } = render(<Evidence ruleType={ruleType} evidence={evidence} />);
    expect(container).toHaveTextContent(sentence);
  });

  it("listsUnknownKeysAsTheyAre", () => {
    render(
      <Evidence
        ruleType="SUPPLIER_BANNED"
        evidence={{ reason: "Fraud", source: "http://x.test" }}
      />,
    );
    expect(screen.getByText("source")).toBeInTheDocument();
    expect(screen.getByText("http://x.test")).toBeInTheDocument();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("listsEverythingWhenTheShapeIsNotTheExpectedOne", () => {
    render(<Evidence ruleType="CERTIFICATE_EXPIRING" evidence={{ validTo: "soon", n: [1, 2] }} />);
    expect(screen.getByText("soon")).toBeInTheDocument();
    expect(screen.getByText("[1,2]")).toBeInTheDocument();
  });

  it("linksEachAffectedBatchOnce", async () => {
    openWith(
      "YIELD_EXCEEDED",
      { ...yieldEvidence, outputAssetIds: [uuid(21), uuid(22)] },
      { ...yieldEvidence, outputAssetIds: [uuid(21)] },
    );
    const batches = within(await screen.findByRole("region", { name: "Affected batches" }));
    const headingRow = batches.getByRole("heading", { name: "Affected batches" }).parentElement;
    expect(headingRow).toHaveTextContent("2 batches");
    expect(within(headingRow as HTMLElement).queryByRole("link")).not.toBeInTheDocument();
    expect(
      batches.getAllByRole("link", { name: /^Batch / }).map((a) => a.getAttribute("href")),
    ).toEqual([`/assets/${uuid(21)}`, `/assets/${uuid(22)}`]);
    expect(batches.getAllByRole("button", { name: /^Copy asset id/ })).toHaveLength(2);
    expect(madeByLink()).toHaveAttribute("href", "/assets?madeBy=SUP-002");
    // Each violation carries its own time.
    const happened = screen.getByRole("region", { name: "What happened" });
    expect(within(happened).getAllByText(/21 Dec 2026/)).toHaveLength(2);
  });

  it("showsNoBatchLinkForAnOlderYieldAlert", async () => {
    openWith("YIELD_EXCEEDED", yieldEvidence);
    await screen.findByRole("region", { name: "Affected batches" });
    expect(screen.queryByRole("link", { name: /^Batch / })).not.toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it.each([
    ["SUPPLIER_BANNED", { reason: "Fraud" }],
    ["TRUST_SCORE_BELOW", { previous: 62, now: 48, threshold: 50 }],
  ] as const)("links %s to the batches the supplier made", async (ruleType, evidence) => {
    openWith(ruleType, evidence);
    await screen.findByRole("region", { name: "Affected batches" });
    expect(madeByLink()).toHaveAttribute("href", "/assets?madeBy=SUP-002");
  });

  it("saysNothingAboutBatchesForAnExpiringCertificate", async () => {
    openWith("CERTIFICATE_EXPIRING", {
      certificateId: uuid(7),
      standard: "SA8000",
      validTo: "2027-01-15",
      withinDays: 30,
    });
    await screen.findByRole("region", { name: "What happened" });
    expect(screen.queryByRole("region", { name: "Affected batches" })).not.toBeInTheDocument();
  });
});
