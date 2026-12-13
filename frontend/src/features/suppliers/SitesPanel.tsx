import { useMutation } from "@tanstack/react-query";
import { MapPin, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { button, cardClass } from "@/ui/controls";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { siteKindLabel, type SupplierResponse } from "./model";
import { useRefreshSupplier } from "./queries";
import { SiteForm } from "./SiteForm";

type Props = { supplierId: string; sites: SupplierResponse["sites"]; canEdit: boolean };

export function SitesPanel({ supplierId, sites, canEdit }: Props) {
  const refresh = useRefreshSupplier(supplierId);
  const [adding, setAdding] = useState(false);

  const remove = useMutation({
    mutationFn: async (siteId: string) => {
      await supplierApi.DELETE("/api/suppliers/{supplierId}/sites/{siteId}", {
        params: { path: { supplierId, siteId } },
      });
    },
    onSettled: refresh,
  });

  return (
    <section className={`${cardClass} flex flex-col gap-4 p-5`} aria-labelledby="sites-h">
      <div className="flex items-center justify-between gap-4">
        <h2 id="sites-h" className="text-md leading-6 font-medium">
          Sites
        </h2>
        {canEdit && !adding && (
          <button type="button" className={button.small} onClick={() => setAdding(true)}>
            <Plus className="size-4" strokeWidth={1.5} aria-hidden="true" />
            Add site
          </button>
        )}
      </div>
      {sites.length === 0 && <p className="text-text-2">No sites yet.</p>}
      <ul>
        {sites.map((s) => (
          <li
            key={s.id}
            className="flex min-h-13 items-center justify-between gap-4 border-t border-hairline first:border-0"
          >
            <div className="flex items-center gap-2">
              <MapPin
                className="size-4 shrink-0 text-text-muted"
                strokeWidth={1.5}
                aria-hidden="true"
              />
              <div>
                <div>{s.name}</div>
                <div className="text-sm text-text-muted">{siteKindLabel[s.kind]}</div>
              </div>
            </div>
            <div className="flex items-center gap-2">
              <code className="font-mono text-sm text-text-muted">
                {s.latitude}, {s.longitude}
              </code>
              {canEdit && (
                <button
                  type="button"
                  aria-label={`Remove ${s.name}`}
                  disabled={remove.isPending}
                  onClick={() => remove.mutate(s.id)}
                  className="grid size-8 place-items-center rounded-control text-text-muted hover:bg-muted hover:text-negative"
                >
                  <Trash2 className="size-4" strokeWidth={1.5} aria-hidden="true" />
                </button>
              )}
            </div>
          </li>
        ))}
      </ul>
      {remove.error && <ProblemNotice problem={remove.error} />}
      {adding && <SiteForm supplierId={supplierId} onDone={() => setAdding(false)} />}
    </section>
  );
}
