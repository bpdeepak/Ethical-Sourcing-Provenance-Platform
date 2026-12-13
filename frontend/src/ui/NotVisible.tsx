import { EyeOff } from "lucide-react";

/** Stands in for fields the API nulls for former holders; never filled from another source. */
export function NotVisible() {
  return (
    <span className="inline-flex items-center gap-2 text-text-muted">
      <EyeOff className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
      <span>Not visible to you</span>
    </span>
  );
}
