import { Link, useMatches } from "@tanstack/react-router";
import { ChevronRight } from "lucide-react";

declare module "@tanstack/react-router" {
  interface StaticDataRouteOption {
    crumb?: string;
  }
}

export function Breadcrumbs() {
  const crumbs = useMatches({
    select: (matches) =>
      matches.flatMap((m) =>
        m.staticData.crumb ? [{ id: m.id, to: m.pathname, label: m.staticData.crumb }] : [],
      ),
  });
  return (
    <nav aria-label="Breadcrumb" className="flex items-center gap-2 text-sm text-text-muted">
      {crumbs.map((c, i) => (
        <span key={c.id} className="flex items-center gap-2">
          {i > 0 && <ChevronRight size={16} strokeWidth={1.5} aria-hidden="true" />}
          {i === crumbs.length - 1 ? (
            <span aria-current="page" className="text-text">
              {c.label}
            </span>
          ) : (
            <Link to={c.to} className="hover:text-text">
              {c.label}
            </Link>
          )}
        </span>
      ))}
    </nav>
  );
}
