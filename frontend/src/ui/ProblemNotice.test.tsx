import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ApiProblem } from "@/api/problem";
import { ProblemNotice } from "./ProblemNotice";

describe("ProblemNotice", () => {
  it("showsTitleDetailReasonsAndRetryAfter", async () => {
    const onRetry = vi.fn();
    render(
      <ProblemNotice
        problem={
          new ApiProblem({
            status: 422,
            title: "Not eligible",
            detail: "Supplier cannot take part",
            reasons: ["certificate expired", "supplier not approved"],
            retryAfterSeconds: 5,
          })
        }
        onRetry={onRetry}
      />,
    );
    expect(screen.getByRole("alert")).toBeInTheDocument();
    expect(screen.getByText("Not eligible")).toBeInTheDocument();
    expect(screen.getByText("Supplier cannot take part")).toBeInTheDocument();
    expect(screen.getAllByRole("listitem").map((li) => li.textContent)).toEqual([
      "certificate expired",
      "supplier not approved",
    ]);
    expect(screen.getByText("Try again in 5 seconds.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(onRetry).toHaveBeenCalledOnce();
  });

  it("omitsRetryWithoutHandler", () => {
    render(<ProblemNotice problem={new Error("boom")} />);
    expect(screen.getByText("boom")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});
