import { Link } from "@tanstack/react-router";
import {
  createColumnHelper,
  flexRender,
  getCoreRowModel,
  useReactTable,
} from "@tanstack/react-table";
import { ChevronRight, Plus, Search } from "lucide-react";
import { useEffect, useState } from "react";
import { useSession } from "@/auth/useSession";
import type { components } from "@/api/supplier";
import { button, cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { StatusBadge } from "@/ui/StatusBadge";
import { materialLabel } from "@/ui/format";
import { PAGE_SIZE, useSuppliers } from "./queries";
import { RegisterSupplierDialog } from "./RegisterSupplierDialog";
import { STATUS_FILTERS, type SupplierStatus } from "./model";

type Row = components["schemas"]["SupplierSummary"];
const col = createColumnHelper<Row>();

const columns = [
  col.accessor("name", {
    header: "Name",
    cell: ({ row }) => (
      <div className="flex flex-col gap-0.5">
        <Link
          to="/suppliers/$supplierId"
          params={{ supplierId: row.original.id }}
          className="font-medium hover:text-accent-ink"
        >
          {row.original.name}
        </Link>
        <span className="font-mono text-sm text-text-muted">{row.original.id}</span>
      </div>
    ),
  }),
  col.accessor("country", {
    header: "Country",
    cell: (c) => <span className="font-mono text-sm text-text-2">{c.getValue()}</span>,
  }),
  col.accessor("trustScore", {
    header: "Trust score",
    cell: (c) => <span className="font-mono text-sm">{c.getValue()}</span>,
  }),
  col.accessor("status", { header: "Status", cell: (c) => <StatusBadge status={c.getValue()} /> }),
  col.display({
    id: "open",
    header: () => <span className="sr-only">Open</span>,
    cell: () => (
      <ChevronRight
        className="ml-auto size-4 text-text-muted"
        strokeWidth={1.5}
        aria-hidden="true"
      />
    ),
  }),
];

function useDebounced<T>(value: T, ms: number) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const t = window.setTimeout(() => setDebounced(value), ms);
    return () => window.clearTimeout(t);
  }, [value, ms]);
  return debounced;
}

export function SuppliersPage() {
  const { user } = useSession();
  const [status, setStatus] = useState<SupplierStatus>();
  const [search, setSearch] = useState("");
  const [page, setPage] = useState(0);
  const [registering, setRegistering] = useState(false);
  const q = useDebounced(search.trim(), 250);

  const { data, error, refetch } = useSuppliers({ status, q, page });
  const rows = data?.content ?? [];
  // TanStack Table returns unmemoizable functions; nothing here is memoized on them.
  // eslint-disable-next-line react-hooks/incompatible-library
  const table = useReactTable({
    data: rows,
    columns,
    getCoreRowModel: getCoreRowModel(),
    manualPagination: true,
    rowCount: data?.page.totalElements,
  });

  const first = (data?.page.number ?? 0) * (data?.page.size ?? PAGE_SIZE) + 1;
  const total = data?.page.totalElements ?? 0;
  const totalPages = data?.page.totalPages ?? 0;
  const filter = (next: SupplierStatus | undefined) => {
    setStatus(next);
    setPage(0);
  };

  return (
    <div className="flex flex-col gap-6">
      <div className="flex items-start justify-between gap-6">
        <div>
          <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Suppliers</h1>
          <p className="mt-1 text-text-2">
            Register suppliers, review their certificates and decide who may take part.
          </p>
        </div>
        {user.roles.includes("officer") && (
          <button type="button" className={button.primary} onClick={() => setRegistering(true)}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Register supplier
          </button>
        )}
      </div>
      <section className={cardClass}>
        <div className="flex items-center justify-between gap-4 px-5 py-4">
          <div
            role="group"
            aria-label="Status"
            className="inline-flex gap-0.5 rounded-control border border-hairline-strong p-0.5"
          >
            {[undefined, ...STATUS_FILTERS].map((s) => (
              <button
                key={s ?? "all"}
                type="button"
                aria-pressed={status === s}
                onClick={() => filter(s)}
                className="h-[30px] rounded-[6px] px-3 text-sm text-text-2 transition-colors duration-(--dur-fast) ease-(--ease) hover:text-text aria-pressed:bg-bg-sunken aria-pressed:text-text aria-pressed:shadow-[inset_0_0_0_1px_var(--hairline)]"
              >
                {s ? materialLabel(s) : "All"}
              </button>
            ))}
          </div>
          <label className="flex h-9 w-80 items-center gap-2 rounded-control border border-hairline-strong bg-surface px-3 text-text-muted focus-within:border-focus focus-within:ring-2 focus-within:ring-focus/25">
            <Search className="size-4 shrink-0" strokeWidth={1.5} aria-hidden="true" />
            <span className="sr-only">Search suppliers</span>
            <input
              type="search"
              placeholder="Search"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setPage(0);
              }}
              className="min-w-0 flex-1 bg-transparent text-text outline-none"
            />
          </label>
        </div>
        {error && (
          <div className="px-5 pb-4">
            <ProblemNotice problem={error} onRetry={() => void refetch()} />
          </div>
        )}
        <table className="w-full border-collapse">
          <thead>
            {table.getHeaderGroups().map((g) => (
              <tr
                key={g.id}
                className="border-b border-hairline-strong text-left text-sm text-text-muted"
              >
                {g.headers.map((h) => (
                  <th
                    key={h.id}
                    scope="col"
                    className={`h-10 px-4 font-medium ${h.column.id === "trustScore" ? "text-right" : ""}`}
                  >
                    {flexRender(h.column.columnDef.header, h.getContext())}
                  </th>
                ))}
              </tr>
            ))}
          </thead>
          <tbody>
            {table.getRowModel().rows.map((r) => (
              <tr
                key={r.id}
                className="border-b border-hairline last:border-0 hover:bg-text/[0.04]"
              >
                {r.getVisibleCells().map((c) => (
                  <td
                    key={c.id}
                    className={`h-13 px-4 py-2 ${c.column.id === "trustScore" ? "text-right" : ""}`}
                  >
                    {flexRender(c.column.columnDef.cell, c.getContext())}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
        {data && rows.length === 0 && (
          <p className="px-5 py-6 text-text-2">No suppliers match these filters.</p>
        )}
        <div className="flex items-center justify-between border-t border-hairline px-5 py-3 text-sm text-text-muted">
          <span>
            {total === 0 ? "0 results" : `${first} to ${first + rows.length - 1} of ${total}`}
          </span>
          <div className="flex gap-2">
            <button
              type="button"
              className={button.small}
              disabled={page === 0}
              onClick={() => setPage(page - 1)}
            >
              Previous
            </button>
            <button
              type="button"
              className={button.small}
              disabled={page + 1 >= totalPages}
              onClick={() => setPage(page + 1)}
            >
              Next
            </button>
          </div>
        </div>
      </section>
      {registering && <RegisterSupplierDialog onClose={() => setRegistering(false)} />}
    </div>
  );
}
