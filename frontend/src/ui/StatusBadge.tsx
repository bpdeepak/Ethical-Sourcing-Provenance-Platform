import {
  Ban,
  CalendarX,
  CircleCheck,
  CircleX,
  Clock,
  GitMerge,
  Hourglass,
  ShieldCheck,
  Truck,
  type LucideIcon,
} from "lucide-react";
import { cn } from "@/lib/utils";
import { materialLabel } from "./format";

const known: Record<string, { word: string; Icon: LucideIcon; tone: string }> = {
  ACTIVE: { word: "Held", Icon: CircleCheck, tone: "text-positive" },
  IN_TRANSIT: { word: "In transit", Icon: Truck, tone: "text-warning" },
  CONSUMED: { word: "Consumed", Icon: GitMerge, tone: "text-text-2" },
  PENDING: { word: "Pending", Icon: Hourglass, tone: "text-warning" },
  APPROVED: { word: "Approved", Icon: CircleCheck, tone: "text-positive" },
  REJECTED: { word: "Rejected", Icon: CircleX, tone: "text-negative" },
  BANNED: { word: "Banned", Icon: Ban, tone: "text-negative" },
  PENDING_VERIFICATION: { word: "Submitted", Icon: Clock, tone: "text-warning" },
  VERIFIED: { word: "Verified", Icon: ShieldCheck, tone: "text-positive" },
  EXPIRED: { word: "Expired", Icon: CalendarX, tone: "text-text-2" },
};

/** Icon, word and colour together, so status never relies on colour alone. */
export function StatusBadge({ status }: { status: string }) {
  const { word, Icon, tone } = known[status] ?? {
    word: materialLabel(status),
    Icon: CircleCheck,
    tone: "text-text-2",
  };
  return (
    <span
      className={cn("inline-flex items-center gap-2 text-sm font-medium whitespace-nowrap", tone)}
    >
      <Icon className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
      <span>{word}</span>
    </span>
  );
}
