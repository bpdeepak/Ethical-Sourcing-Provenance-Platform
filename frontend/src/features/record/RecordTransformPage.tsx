import { useMemo, useState } from "react";
import type { components } from "@/api/provenance";
import { useAssets } from "@/features/assets/queries";
import { LIST_LIMIT, TruncatedNotice } from "@/features/assets/TruncatedNotice";
import { MergeCard } from "@/features/trace/MergeCard";
import { useSession } from "@/auth/useSession";
import { ProblemNotice } from "@/ui/ProblemNotice";
import { Recorded } from "./Recorded";
import { SitePicker } from "./SitePicker";
import { TransformInputs } from "./TransformInputs";
import { TransformOutputs } from "./TransformOutputs";
import {
  distinctMaterials,
  newRow,
  previewOutputs,
  validateTransform,
  type OutputRow,
  type TransformErrors,
} from "./transform";
import { normaliseMaterial } from "./fields";
import { useLedgerWrite, type LedgerWriteResult } from "./useLedgerWrite";
import { useMySites } from "./useMySites";
import { WriteFooter } from "./WriteFooter";
import { WriteProblem } from "./WriteProblem";

type TransformRequest = components["schemas"]["TransformRequest"];

export function RecordTransformPage() {
  const [form, setForm] = useState(0);
  return <TransformForm key={form} onAgain={() => setForm(form + 1)} />;
}

function TransformForm({ onAgain }: { onAgain: () => void }) {
  const { user } = useSession();
  const sites = useMySites();
  const list = useAssets({ page: 0, size: LIST_LIMIT });
  const [selected, setSelected] = useState<string[]>([]);
  const [siteId, setSiteId] = useState("");
  const [rows, setRows] = useState<OutputRow[]>(() => [newRow()]);
  const [errors, setErrors] = useState<TransformErrors>();
  const [done, setDone] = useState<LedgerWriteResult>();

  const write = useLedgerWrite<TransformRequest>("/api/provenance/transformations", () => ({
    inputs: selected,
    siteId,
    outputs: rows.map((r) => ({
      material: normaliseMaterial(r.material),
      quantity: Number(r.quantity),
      unit: r.unit,
    })),
  }));

  // The list also holds shipments consigned to this supplier; only what it holds can be used.
  const held = useMemo(
    () => (list.data?.content ?? []).filter((a) => a.holderSupplierId === user.supplierId),
    [list.data, user.supplierId],
  );
  const chosen = held.filter((a) => selected.includes(a.id));
  const siteName = sites.find((s) => s.id === siteId)?.name;

  if (done) {
    return (
      <Page>
        <Recorded
          title="Transformation recorded"
          result={done}
          againLabel="Record another"
          onAgain={onAgain}
        />
      </Page>
    );
  }
  const notice = list.error && (
    <ProblemNotice problem={list.error} onRetry={() => void list.refetch()} />
  );
  if (notice && !list.data) return <Page>{notice}</Page>;

  function submit(e: React.FormEvent) {
    e.preventDefault();
    const found = validateTransform(selected, siteId, rows);
    setErrors(found);
    if (!found) write.submit().then(setDone, () => {});
  }

  const toggle = (id: string) =>
    setSelected((cur) => (cur.includes(id) ? cur.filter((x) => x !== id) : [...cur, id]));

  return (
    <Page>
      {notice}
      <div className="grid grid-cols-[minmax(0,1fr)_minmax(0,420px)] items-start gap-6">
        <form onSubmit={submit} noValidate className="flex flex-col gap-6">
          <TruncatedNotice shown={list.data?.content.length ?? 0} total={list.data?.total ?? 0} />
          <TransformInputs
            assets={held}
            selected={selected}
            onToggle={toggle}
            error={errors?.inputs}
          />
          <SitePicker sites={sites} value={siteId} onChange={setSiteId} error={errors?.site} />
          <TransformOutputs
            rows={rows}
            onChange={setRows}
            suggestions={[...new Set(chosen.map((a) => a.material))]}
            errors={errors?.rows ?? {}}
            error={errors?.outputs}
          />
          {write.problem && (
            <WriteProblem problem={write.problem} materials={distinctMaterials(rows)} />
          )}
          <WriteFooter
            requestId={write.requestId}
            pending={write.pending}
            submitLabel="Record transformation"
            onCancel={() => history.back()}
          />
        </form>
        <section aria-label="Preview" className="flex flex-col gap-3">
          <p className="text-sm text-text-muted">Preview, updates as you type</p>
          <MergeCard
            inputs={chosen.map(({ id, material, quantity, unit }) => ({
              id,
              material,
              quantity,
              unit,
            }))}
            outputs={previewOutputs(rows)}
            inputsNote="Pick the batches you used"
            siteLabel={siteName ?? "Choose a site"}
            supplierLabel={<code className="font-mono text-sm">{user.supplierId}</code>}
            whenLabel="Not recorded yet"
          />
        </section>
      </div>
    </Page>
  );
}

function Page({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-xl leading-9 font-medium tracking-[-0.01em]">Record transformation</h1>
        <p className="mt-1 text-text-2">
          Pick the batches you used, the site where it happened and what came out.
        </p>
      </div>
      {children}
    </div>
  );
}
