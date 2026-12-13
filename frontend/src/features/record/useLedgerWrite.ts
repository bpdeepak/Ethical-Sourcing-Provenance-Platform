import { useQueryClient } from "@tanstack/react-query";
import { useCallback, useRef, useState } from "react";
import { provenanceApi } from "@/api/client";
import type { components } from "@/api/provenance";
import { ApiProblem } from "@/api/problem";

export type LedgerWriteResult = components["schemas"]["LedgerWriteResult"];

type WritePath =
  | "/api/provenance/assets"
  | "/api/provenance/transformations"
  | "/api/provenance/assets/{id}/shipments"
  | "/api/provenance/assets/{id}/shipments/cancel"
  | "/api/provenance/assets/{id}/receipt";

type Post = (
  path: WritePath,
  init: { body: unknown; params: { path: { id: string } } | undefined },
) => Promise<{ data?: LedgerWriteResult }>;

// One generic call site instead of five casts; the path and body types are checked by the callers' tests.
const post = provenanceApi.POST as unknown as Post;

const unreachable = () =>
  new ApiProblem({
    status: 0,
    title: "Could not reach the server",
    detail: "Check your connection and submit again. Nothing is recorded twice.",
  });

/**
 * One requestId per mounted form, reused by every retry, so a double click or a retry after a
 * timeout replays on the server instead of writing a second event. It changes only after success.
 */
export function useLedgerWrite<TBody extends { requestId: string }>(
  path: WritePath,
  buildBody: () => Omit<TBody, "requestId">,
  assetId?: string,
) {
  const client = useQueryClient();
  const [requestId, setRequestId] = useState(() => crypto.randomUUID());
  const [pending, setPending] = useState(false);
  const [problem, setProblem] = useState<ApiProblem | null>(null);
  const inFlight = useRef<Promise<LedgerWriteResult> | null>(null);

  const submit = useCallback((): Promise<LedgerWriteResult> => {
    if (inFlight.current) return inFlight.current;
    setPending(true);
    setProblem(null);
    const run = async () => {
      try {
        const { data } = await post(path, {
          body: { ...buildBody(), requestId },
          params: assetId ? { path: { id: assetId } } : undefined,
        });
        if (!data) throw new Error("Empty write response");
        setRequestId(crypto.randomUUID());
        // Not awaited: a refetch failure must never make a recorded write look failed.
        void Promise.allSettled(
          ["assets", "asset", "trace", "verify"].map((key) =>
            client.invalidateQueries({ queryKey: [key] }),
          ),
        );
        return data;
      } catch (e) {
        setProblem(e instanceof ApiProblem ? e : unreachable());
        throw e;
      } finally {
        inFlight.current = null;
        setPending(false);
      }
    };
    inFlight.current = run();
    return inFlight.current;
  }, [path, buildBody, assetId, requestId, client]);

  return { submit, requestId, pending, problem };
}
