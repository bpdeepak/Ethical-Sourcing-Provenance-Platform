import { CircleAlert, Info, OctagonX, TriangleAlert, type LucideIcon } from "lucide-react";
import type { components } from "@/api/compliance";
import { cn } from "@/lib/utils";

type Schemas = components["schemas"];
type Severity = Schemas["AlertResponse"]["severity"] | Schemas["FindingItem"]["severity"];

const levels: Record<Severity, { word: string; Icon: LucideIcon; tone: string }> = {
  LOW: { word: "Low", Icon: Info, tone: "text-text-2" },
  MINOR: { word: "Minor", Icon: Info, tone: "text-text-2" },
  MEDIUM: { word: "Medium", Icon: CircleAlert, tone: "text-warning" },
  MAJOR: { word: "Major", Icon: CircleAlert, tone: "text-warning" },
  HIGH: { word: "High", Icon: TriangleAlert, tone: "text-negative" },
  CRITICAL: { word: "Critical", Icon: OctagonX, tone: "text-negative" },
};

export function SeverityBadge({ severity }: { severity: Severity }) {
  const { word, Icon, tone } = levels[severity];
  return (
    <span
      className={cn("inline-flex items-center gap-2 text-sm font-medium whitespace-nowrap", tone)}
    >
      <Icon className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
      <span>{word}</span>
    </span>
  );
}
