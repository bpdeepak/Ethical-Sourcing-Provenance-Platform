import { QueryClient } from "@tanstack/react-query";
import { ApiProblem } from "./problem";

// Only a 503 (compliance check or trace timed out) is worth retrying; 4xx are final answers.
export function shouldRetry(failureCount: number, error: unknown) {
  return error instanceof ApiProblem && error.status === 503 && failureCount < 2;
}

export const queryClient = new QueryClient({ defaultOptions: { queries: { retry: shouldRetry } } });
