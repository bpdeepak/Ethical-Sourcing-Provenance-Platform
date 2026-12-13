import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { supplierApi } from "@/api/client";
import { button, inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { siteKindLabel, type SiteKind } from "./model";
import { useRefreshSupplier } from "./queries";
import { validateSite, type SiteDraft, type SiteErrors } from "./sites";

const empty: SiteDraft = { name: "", kind: "FARM", latitude: "", longitude: "" };

export function SiteForm({ supplierId, onDone }: { supplierId: string; onDone: () => void }) {
  const refresh = useRefreshSupplier(supplierId);
  const [draft, setDraft] = useState(empty);
  const [errors, setErrors] = useState<SiteErrors>({});

  const save = useMutation({
    mutationFn: async (d: SiteDraft) => {
      await supplierApi.POST("/api/suppliers/{supplierId}/sites", {
        params: { path: { supplierId } },
        body: {
          name: d.name.trim(),
          kind: d.kind,
          latitude: Number(d.latitude),
          longitude: Number(d.longitude),
        },
      });
    },
    onSuccess: async () => {
      await refresh();
      onDone();
    },
  });

  const set = (key: keyof SiteDraft) => (e: { target: { value: string } }) =>
    setDraft((d) => ({ ...d, [key]: e.target.value }));

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const found = validateSite(draft);
    setErrors(found);
    if (Object.keys(found).length === 0) save.mutate(draft);
  }

  return (
    <form
      onSubmit={submit}
      noValidate
      className="flex flex-col gap-4 rounded-inner bg-bg-sunken p-4"
    >
      <Field label="Site name" error={errors.name}>
        {(p) => <input {...p} className={inputClass} value={draft.name} onChange={set("name")} />}
      </Field>
      <Field label="Kind">
        {(p) => (
          <select {...p} className={inputClass} value={draft.kind} onChange={set("kind")}>
            {(Object.keys(siteKindLabel) as SiteKind[]).map((k) => (
              <option key={k} value={k}>
                {siteKindLabel[k]}
              </option>
            ))}
          </select>
        )}
      </Field>
      <div className="grid grid-cols-2 gap-4">
        <Field label="Latitude" error={errors.latitude}>
          {(p) => (
            <input
              {...p}
              inputMode="decimal"
              className={`${inputClass} font-mono text-sm`}
              value={draft.latitude}
              onChange={set("latitude")}
            />
          )}
        </Field>
        <Field label="Longitude" error={errors.longitude}>
          {(p) => (
            <input
              {...p}
              inputMode="decimal"
              className={`${inputClass} font-mono text-sm`}
              value={draft.longitude}
              onChange={set("longitude")}
            />
          )}
        </Field>
      </div>
      {save.error && <ProblemNotice problem={save.error} />}
      <div className="flex justify-end gap-2">
        <button type="button" className={button.secondary} onClick={onDone}>
          Cancel
        </button>
        <button type="submit" className={button.primary} disabled={save.isPending}>
          Save site
        </button>
      </div>
    </form>
  );
}
