import { cn } from "@/lib/utils";
import { formatQuantity } from "./format";

/** Wraps rather than overflows so absurdly large values stay inside their card. */
export function Quantity({
  value,
  unit,
  className,
}: {
  value: number;
  unit: string;
  className?: string;
}) {
  return (
    <span
      data-part="quantity"
      className={cn("font-mono text-sm tabular-nums min-w-0 [overflow-wrap:anywhere]", className)}
    >
      {formatQuantity(value, unit)}
    </span>
  );
}
