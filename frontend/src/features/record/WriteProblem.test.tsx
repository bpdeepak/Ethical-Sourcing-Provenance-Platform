import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ApiProblem } from "@/api/problem";
import { WriteProblem } from "./WriteProblem";

const base = "https://errors.ethicalsource.dev/";
const problem = (type: string) =>
  new ApiProblem({
    status: 503,
    title: "Service Unavailable",
    type: base + type,
    retryAfterSeconds: 5,
  });

describe("WriteProblem 503", () => {
  it.each([
    ["supplier-unavailable", "Compliance check unavailable, try again in 5 s"],
    ["upstream-unavailable", "The ledger service is unavailable, try again in 5 s"],
    ["trace-timeout", "The trace took too long, try again in 5 s"],
    ["something-else", "Service temporarily unavailable, try again in 5 s"],
  ])("%s", (type, title) => {
    render(<WriteProblem problem={problem(type)} />);
    expect(screen.getByText(title)).toBeVisible();
  });
});
