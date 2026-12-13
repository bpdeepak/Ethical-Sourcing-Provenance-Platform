import { cn } from "@/lib/utils";

type Props = { events: number; brokenAt?: number };

/** One segment per ledger event; a broken link is a dashed gap, not only a colour change. */
export function ChainStrip({ events, brokenAt }: Props) {
  const label =
    brokenAt === undefined
      ? `${events} ledger events, all linked`
      : `${events} ledger events, link ${brokenAt} of ${events} broken`;
  return (
    <div role="group" aria-label={label} className="flex h-4 items-end gap-0.5">
      {Array.from({ length: events }, (_, i) => {
        const n = i + 1;
        if (n === brokenAt) {
          return (
            <span
              key={n}
              data-seg
              data-gap
              role="img"
              aria-label={`link ${n} of ${events} broken`}
              className="h-4 min-w-0 flex-1 rounded-[2px] border border-dashed border-negative"
            />
          );
        }
        const unconfirmed = brokenAt !== undefined && n > brokenAt;
        return (
          <span
            key={n}
            data-seg
            data-unconfirmed={unconfirmed ? "" : undefined}
            aria-hidden="true"
            title={`Event ${n}${unconfirmed ? ": not confirmed" : ""}`}
            className={cn(
              "h-2 min-w-0 flex-1 rounded-[2px] bg-accent transition-colors duration-180",
              unconfirmed && "bg-hairline-strong",
            )}
          />
        );
      })}
    </div>
  );
}
