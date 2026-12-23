import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { StatusBadge } from "./StatusBadge";

describe("StatusBadge", () => {
  it.each([
    ["ACTIVE", "Held", "text-positive"],
    ["IN_TRANSIT", "In transit", "text-warning"],
    ["CONSUMED", "Consumed", "text-text-2"],
  ])("%sShowsIconWordAndColour", (status, word, colour) => {
    const { container } = render(<StatusBadge status={status} />);
    const badge = screen.getByText(word).parentElement!;
    expect(badge).toHaveClass(colour);
    expect(container.querySelector("svg")).toHaveAttribute("aria-hidden", "true");
  });

  const added = [
    ["OPEN", "Open"],
    ["ACKNOWLEDGED", "Acknowledged"],
    ["RESOLVED", "Resolved"],
    ["DISMISSED", "Dismissed"],
    ["SCHEDULED", "Scheduled"],
    ["IN_PROGRESS", "In progress"],
    ["CLOSED", "Closed"],
    ["CANCELLED", "Cancelled"],
    ["PASSED", "Passed"],
    ["FAILED", "Failed"],
  ];

  it("everyNewStatusHasItsOwnWordAndIcon", () => {
    const icons = added.map(([status, word]) => {
      const { container, unmount } = render(<StatusBadge status={status!} />);
      expect(screen.getByText(word!)).toBeInTheDocument();
      const icon = container.querySelector("svg")!.innerHTML;
      unmount();
      return icon;
    });
    expect(new Set(icons).size).toBe(added.length);
  });
});
