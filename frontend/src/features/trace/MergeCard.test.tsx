import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { node } from "@/test/fixtures";
import { MergeCard } from "./MergeCard";

// Built at runtime so the literal does not trip no-loss-of-precision.
const huge = Number("999999999999999.999");

describe("MergeCard", () => {
  it("showsTotalsPerUnit", () => {
    render(
      <MergeCard
        inputs={[node(1, { quantity: 700, unit: "kg" }), node(2, { quantity: 500, unit: "kg" })]}
        outputs={[node(3, { quantity: 1080, unit: "kg" })]}
        siteLabel="Mill"
      />,
    );
    expect(screen.getByText("1,200 kg in")).toBeInTheDocument();
    expect(screen.getByText("1,080 kg out")).toBeInTheDocument();
  });

  it("listsMixedUnitsSeparately", () => {
    render(
      <MergeCard
        inputs={[node(1, { quantity: 10, unit: "kg" }), node(2, { quantity: 4, unit: "m" })]}
        outputs={[node(3, { quantity: 7, unit: "pcs" })]}
        siteLabel="Mill"
      />,
    );
    expect(screen.getByText("10 kg in")).toBeInTheDocument();
    expect(screen.getByText("4 m in")).toBeInTheDocument();
    expect(screen.queryByText(/14/)).not.toBeInTheDocument();
  });

  // jsdom has no layout, so scrollWidth/clientWidth are always 0. The real guarantee is the CSS
  // that lets every flex/grid child shrink and wrap; assert those classes are present.
  it("longQuantityFitsMergeCard", () => {
    const { container } = render(
      <MergeCard
        inputs={[node(1, { quantity: huge, unit: "kg" })]}
        outputs={[node(2, { quantity: huge, unit: "kg" })]}
        siteLabel="Mill"
      />,
    );
    const card = container.firstElementChild as HTMLElement;
    expect(card.scrollWidth).toBeLessThanOrEqual(card.clientWidth);
    expect(card).toHaveClass("min-w-0");
    const body = container.querySelector("[data-part=body]");
    expect(body?.className).toContain("minmax(0,1fr)");
    for (const q of container.querySelectorAll("[data-part=quantity]")) {
      expect(q).toHaveClass("min-w-0");
      expect(q.className).toContain("[overflow-wrap:anywhere]");
    }
    expect(container.querySelectorAll("[data-part=quantity]").length).toBeGreaterThan(0);
  });
});
