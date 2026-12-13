import { describe, expect, it } from "vitest";
import { ApiProblem } from "./problem";
import { shouldRetry } from "./queryClient";

describe("queryClient retry", () => {
  it("retriesOnly503TwiceAndNever4xx", () => {
    const unavailable = new ApiProblem({ status: 503 });
    expect(shouldRetry(0, unavailable)).toBe(true);
    expect(shouldRetry(1, unavailable)).toBe(true);
    expect(shouldRetry(2, unavailable)).toBe(false);
    expect(shouldRetry(0, new ApiProblem({ status: 404 }))).toBe(false);
    expect(shouldRetry(0, new ApiProblem({ status: 422 }))).toBe(false);
  });
});
