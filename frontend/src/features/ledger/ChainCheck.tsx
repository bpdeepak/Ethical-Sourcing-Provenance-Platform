import { useQuery } from "@tanstack/react-query";
import { CircleAlert, Clock, ShieldAlert, ShieldCheck } from "lucide-react";
import { provenanceApi } from "@/api/client";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { formatClock, shortId } from "@/ui/format";
import { ChainStrip } from "./ChainStrip";

const reasonCopy: Record<string, string> = {
  HASH_MISMATCH: "contents changed after it was recorded",
  PREV_HASH_MISMATCH: "does not link to the event before it",
  HEAD_MISMATCH: "asset's latest link does not match its last event",
};

type Props = {
  assetId: string;
  /** The asset's own events, in order; lets a failed check point at the broken one. */
  events?: { eventId: string }[];
};

export function ChainCheck({ assetId, events }: Props) {
  const { data, error, isFetching, dataUpdatedAt, refetch } = useQuery({
    queryKey: ["verify", assetId],
    // A verification is only meaningful when fresh, so never reuse a cached answer.
    staleTime: 0,
    gcTime: 0,
    // The user has Re-verify; the global 503 retries would only prolong "checking".
    retry: false,
    queryFn: async () => {
      const { data } = await provenanceApi.GET("/api/provenance/assets/{id}/verify", {
        params: { path: { id: assetId } },
      });
      if (!data) throw new Error("Empty verify response");
      return data;
    },
  });

  const checking = isFetching;
  const brokenIndex = events?.findIndex((e) => e.eventId === data?.firstBroken?.eventId) ?? -1;
  const brokenAt = brokenIndex >= 0 ? brokenIndex + 1 : undefined;
  const failedToRun = error && !checking;
  const button = (
    <button
      type="button"
      disabled={checking}
      onClick={() => void refetch()}
      className="h-8 rounded-control px-3 text-sm font-medium shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted disabled:text-text-muted disabled:hover:bg-transparent"
    >
      {checking ? "Checking chain…" : "Re-verify"}
    </button>
  );

  let heading = failedToRun ? "Chain check did not finish" : "Chain check";
  let sub: string | undefined;
  let tone = failedToRun ? "text-negative" : "text-text-2";
  let Icon = failedToRun ? CircleAlert : Clock;
  if (checking) {
    heading = "Checking chain…";
    sub = "This takes a moment";
  } else if (data?.valid) {
    heading = "Chain check passed";
    tone = "text-positive";
    Icon = ShieldCheck;
    const detail =
      data.eventsChecked == null
        ? "Chain intact"
        : `${data.eventsChecked} events, each linked to the one before`;
    sub = `Checked ${formatClock(new Date(dataUpdatedAt))} · ${detail}`;
  } else if (data) {
    heading = "Chain check failed";
    tone = "text-negative";
    Icon = ShieldAlert;
    const b = data.firstBroken;
    if (brokenAt) heading = `${heading} at event ${brokenAt}`;
    const why = b
      ? `Event ${shortId(b.eventId)}: ${reasonCopy[b.reason] ?? b.reason}`
      : "Chain is broken";
    sub = why;
  }

  return (
    <section
      aria-labelledby="chain-check-h"
      className="flex flex-col gap-4 rounded-card border border-hairline bg-surface-raised p-5 shadow-card"
    >
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-3">
          <span className={`flex ${tone}`}>
            <Icon className="size-5" strokeWidth={1.5} aria-hidden="true" />
          </span>
          <div>
            <h2 id="chain-check-h" className={`text-md font-medium leading-6 ${tone}`}>
              {heading}
            </h2>
            {sub && !failedToRun && (
              <p className="mt-0.5 text-sm text-text-2" aria-live="polite">
                {sub}
              </p>
            )}
          </div>
        </div>
        {!failedToRun && button}
      </div>
      {failedToRun && <ProblemNotice problem={error} onRetry={() => void refetch()} />}
      {data?.valid && !checking && data.eventsChecked != null && data.eventsChecked > 0 && (
        <ChainStrip events={data.eventsChecked} />
      )}
      {data && !data.valid && !checking && brokenAt && events && (
        <ChainStrip events={events.length} brokenAt={brokenAt} />
      )}
    </section>
  );
}
