import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Quantity } from "./Quantity";
import { formatQuantity } from "./format";

describe("Quantity", () => {
  it("groupsThousandsAndTrimsToThreeDecimals", () => {
    expect(formatQuantity(1200, "kg")).toBe("1,200 kg");
    expect(formatQuantity(1.23456, "m")).toBe("1.235 m");
  });

  it("rendersMono", () => {
    render(<Quantity value={1200} unit="kg" />);
    expect(screen.getByText("1,200 kg")).toHaveClass("font-mono");
  });
});
