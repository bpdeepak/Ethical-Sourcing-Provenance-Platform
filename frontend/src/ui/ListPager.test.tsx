import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ListPager } from "./ListPager";

describe("ListPager", () => {
  it.each([
    [0, 0, "0 results", true, true],
    [0, 45, "1 to 20 of 45", true, false],
    [2, 45, "41 to 45 of 45", false, true],
  ])("page %i of %i results", (page, total, text, noPrevious, noNext) => {
    render(<ListPager page={page} size={20} total={total} onPage={() => {}} />);
    expect(screen.getByText(text)).toBeInTheDocument();
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Previous" }).disabled).toBe(
      noPrevious,
    );
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Next" }).disabled).toBe(noNext);
  });
});
