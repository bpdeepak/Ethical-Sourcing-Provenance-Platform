import { fireEvent, render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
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

  it.each([
    [7, 45, 2],
    [3, 40, 1],
    [2, 0, 0],
  ])("page %i of %i results is past the end", (page, total, lastPage) => {
    const onPage = vi.fn();
    render(<ListPager page={page} size={20} total={total} onPage={onPage} />);
    expect(screen.getByText("Nothing on this page")).toBeInTheDocument();
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Next" }).disabled).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: "Previous" }));
    expect(onPage).toHaveBeenCalledWith(lastPage);
  });

  it("claimsNothingAndStaysCloseWhileTheTotalIsUnknown", () => {
    const onPage = vi.fn();
    render(<ListPager page={7} size={20} total={undefined} onPage={onPage} />);
    expect(screen.queryByText(/Nothing on this page|results/)).not.toBeInTheDocument();
    expect(screen.getByRole<HTMLButtonElement>("button", { name: "Next" }).disabled).toBe(true);
    fireEvent.click(screen.getByRole("button", { name: "Previous" }));
    expect(onPage).toHaveBeenCalledWith(6);
  });
});
