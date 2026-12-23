import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { SeverityBadge } from "./SeverityBadge";

describe("SeverityBadge", () => {
  it.each([
    [
      ["LOW", "Low", "text-text-2"],
      ["MEDIUM", "Medium", "text-warning"],
      ["HIGH", "High", "text-negative"],
      ["CRITICAL", "Critical", "text-negative"],
    ],
    [
      ["MINOR", "Minor", "text-text-2"],
      ["MAJOR", "Major", "text-warning"],
      ["CRITICAL", "Critical", "text-negative"],
    ],
  ] as const)("everyLevelHasItsOwnIconWordAndColour %#", (...scale) => {
    const icons = scale.map(([severity, word, colour]) => {
      const { container, unmount } = render(<SeverityBadge severity={severity} />);
      expect(screen.getByText(word).parentElement).toHaveClass(colour);
      const svg = container.querySelector("svg")!;
      expect(svg).toHaveAttribute("aria-hidden", "true");
      const icon = svg.innerHTML;
      unmount();
      return icon;
    });
    expect(new Set(icons).size).toBe(scale.length);
  });
});
