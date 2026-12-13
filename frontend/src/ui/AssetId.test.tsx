import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { AssetId } from "./AssetId";

const id = "a94f03d1-6e27-4c5b-8d90-1f3a7b5c2e64";

describe("AssetId", () => {
  it("showsShortIdInMonoWithFullInTitle", () => {
    render(<AssetId id={id} />);
    const code = screen.getByText("a94f03d1");
    expect(code.tagName).toBe("CODE");
    expect(code).toHaveAttribute("title", id);
  });

  it("copiesFullId", async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    render(<AssetId id={id} />);
    await userEvent.click(screen.getByRole("button", { name: "Copy asset id a94f03d1" }));
    expect(writeText).toHaveBeenCalledWith(id);
    expect(
      await screen.findByRole("button", { name: "Copied asset id a94f03d1" }),
    ).toBeInTheDocument();
  });
});
