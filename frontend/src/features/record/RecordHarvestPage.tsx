import { useState } from "react";
import type { components } from "@/api/provenance";
import { inputClass } from "@/ui/controls";
import { Field } from "@/ui/Field";
import { materialError, normaliseMaterial, quantityError, UNITS } from "./fields";
import { Recorded } from "./Recorded";
import { SitePicker } from "./SitePicker";
import { useLedgerWrite, type LedgerWriteResult } from "./useLedgerWrite";
import { useMySites } from "./useMySites";
import { WriteFooter } from "./WriteFooter";
import { WriteProblem } from "./WriteProblem";

type CreateRequest = components["schemas"]["CreateAssetRequest"];

export function RecordHarvestPage() {
  const [form, setForm] = useState(0);
  return <HarvestForm key={form} onAgain={() => setForm(form + 1)} />;
}

function HarvestForm({ onAgain }: { onAgain: () => void }) {
  const sites = useMySites();
  const [material, setMaterial] = useState("");
  const [quantity, setQuantity] = useState("");
  const [unit, setUnit] = useState<string>("kg");
  const [siteId, setSiteId] = useState("");
  const [errors, setErrors] = useState<Record<string, string | undefined>>({});
  const [done, setDone] = useState<LedgerWriteResult>();
  const write = useLedgerWrite<CreateRequest>("/api/provenance/assets", () => ({
    material: normaliseMaterial(material),
    quantity: Number(quantity),
    unit,
    siteId,
  }));

  if (done) {
    return (
      <Page>
        <Recorded
          title="Harvest recorded"
          result={done}
          againLabel="Record another"
          onAgain={onAgain}
        />
      </Page>
    );
  }

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const next = {
      material: materialError(material),
      quantity: quantityError(quantity),
      site: siteId ? undefined : "Choose the site where it was harvested",
    };
    setErrors(next);
    if (Object.values(next).some(Boolean)) return;
    write.submit().then(setDone, () => {});
  }

  return (
    <Page>
      <form onSubmit={submit} noValidate className="flex max-w-xl flex-col gap-5">
        <Field label="Material" error={errors.material} hint="For example COTTON">
          {(p) => (
            <input
              {...p}
              className={inputClass}
              value={material}
              onChange={(e) => setMaterial(e.target.value)}
            />
          )}
        </Field>
        <div className="grid grid-cols-[minmax(0,1fr)_120px] gap-4">
          <Field label="Quantity" error={errors.quantity}>
            {(p) => (
              <input
                {...p}
                inputMode="decimal"
                className={`${inputClass} font-mono text-sm`}
                value={quantity}
                onChange={(e) => setQuantity(e.target.value)}
              />
            )}
          </Field>
          <Field label="Unit">
            {(p) => (
              <select
                {...p}
                className={inputClass}
                value={unit}
                onChange={(e) => setUnit(e.target.value)}
              >
                {UNITS.map((u) => (
                  <option key={u}>{u}</option>
                ))}
              </select>
            )}
          </Field>
        </div>
        <SitePicker sites={sites} value={siteId} onChange={setSiteId} error={errors.site} />
        {write.problem && (
          <WriteProblem problem={write.problem} materials={[normaliseMaterial(material)]} />
        )}
        <WriteFooter
          requestId={write.requestId}
          pending={write.pending}
          submitLabel="Record harvest"
          onCancel={() => history.back()}
        />
      </form>
    </Page>
  );
}

function Page({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Record harvest</h1>
        <p className="mt-1 text-text-2">Add a new batch of raw material at one of your sites.</p>
      </div>
      {children}
    </div>
  );
}
