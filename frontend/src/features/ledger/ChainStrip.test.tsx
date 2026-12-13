import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ChainStrip } from "./ChainStrip";

describe("ChainStrip", () => {
  it("rendersOneSegmentPerEvent", () => {
    const { container } = render(<ChainStrip events={13} />);
    expect(container.querySelectorAll("[data-seg]")).toHaveLength(13);
    expect(screen.getByLabelText("13 ledger events, all linked")).toBeInTheDocument();
  });

  it("brokenLinkIsAGapNotOnlyColour", () => {
    const { container } = render(<ChainStrip events={13} brokenAt={4} />);
    const gap = screen.getByLabelText("link 4 of 13 broken");
    expect(gap).toHaveAttribute("data-gap");
    expect(container.querySelectorAll("[data-gap]")).toHaveLength(1);
    expect(container.querySelectorAll("[data-seg]")).toHaveLength(13);
    expect(container.querySelectorAll("[data-unconfirmed]")).toHaveLength(9);
  });
});
