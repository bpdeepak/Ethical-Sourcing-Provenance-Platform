import { Link } from "@tanstack/react-router";
import { NAV } from "./nav";
import type { SessionUser } from "@/auth/roles";

const ROLE_LABEL = { officer: "Officer", auditor: "Auditor", supplier: "Supplier" } as const;

export function Sidebar({ user }: { user: SessionUser }) {
  // One "Oversight" label even when the officer matches two groups.
  const groups = NAV.filter(
    (g) =>
      g.roles.some((r) => user.roles.includes(r)) && !(g.unless && user.roles.includes(g.unless)),
  ).reduce<{ label: string; items: (typeof NAV)[number]["items"] }[]>((acc, g) => {
    const same = acc.find((a) => a.label === g.label);
    if (same) same.items = [...same.items, ...g.items];
    else acc.push({ label: g.label, items: [...g.items] });
    return acc;
  }, []);

  return (
    <aside className="sticky top-0 flex h-screen w-62 shrink-0 flex-col gap-6 border-r border-hairline bg-bg-sunken px-3 py-4">
      <div className="flex h-9 items-center gap-2 px-2 text-md font-medium">
        <span className="size-4 rounded-[4px] bg-accent" aria-hidden="true" />
        Provenance
      </div>
      {groups.map((group) => (
        <div key={group.label} className="flex flex-col gap-2">
          <div className="px-2 text-xs leading-4 text-text-muted">{group.label}</div>
          <nav aria-label={group.label} className="flex flex-col gap-0.5">
            {group.items.map(({ label, to, Icon }) => (
              <Link
                key={to}
                to={to}
                className="group flex h-(--nav-row) items-center gap-2 rounded-control px-2 text-text-2 transition-colors duration-(--dur-fast) ease-(--ease) hover:bg-text/5 hover:text-text data-[status=active]:bg-surface-raised data-[status=active]:text-text data-[status=active]:shadow-[inset_0_0_0_1px_var(--hairline)]"
              >
                <Icon
                  size={16}
                  strokeWidth={1.5}
                  aria-hidden="true"
                  className="group-data-[status=active]:text-accent-ink"
                />
                <span>{label}</span>
              </Link>
            ))}
          </nav>
        </div>
      ))}
      <div className="mt-auto px-2 text-xs leading-4 text-text-muted">
        {user.roles.map((r) => ROLE_LABEL[r]).join(", ")}
        {user.supplierId && ` · ${user.supplierId}`}
      </div>
    </aside>
  );
}
