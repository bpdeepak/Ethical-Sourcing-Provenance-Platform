import type { MergeItem } from "@/features/trace/MergeCard";
import { materialError, normaliseMaterial, quantityError } from "./fields";

export const MAX_OUTPUT_MATERIALS = 5;
export const MAX_OUTPUT_ROWS = 20;
export const MAX_INPUTS = 20;

export type OutputRow = { key: string; material: string; quantity: string; unit: string };
export type RowErrors = { material?: string; quantity?: string };

export const newRow = (unit = "kg"): OutputRow => ({
  key: crypto.randomUUID(),
  material: "",
  quantity: "",
  unit,
});

export const distinctMaterials = (rows: OutputRow[]) => [
  ...new Set(rows.map((r) => normaliseMaterial(r.material)).filter(Boolean)),
];

/** Why another output row cannot be added, or undefined when it can. */
export function addOutputBlockedReason(rows: OutputRow[]): string | undefined {
  if (distinctMaterials(rows).length >= MAX_OUTPUT_MATERIALS)
    return `Up to ${MAX_OUTPUT_MATERIALS} different materials per transformation`;
  if (rows.length >= MAX_OUTPUT_ROWS) return `Up to ${MAX_OUTPUT_ROWS} outputs per transformation`;
  return undefined;
}

/** Rows complete enough to show in the live preview. */
export function previewOutputs(rows: OutputRow[]): MergeItem[] {
  return rows
    .filter((r) => !materialError(r.material) && !quantityError(r.quantity))
    .map((r) => ({
      material: normaliseMaterial(r.material),
      quantity: Number(r.quantity),
      unit: r.unit,
      note: "new asset",
    }));
}

export type TransformErrors = {
  inputs?: string;
  site?: string;
  outputs?: string;
  rows: Record<string, RowErrors>;
};

export function validateTransform(inputs: string[], siteId: string, rows: OutputRow[]) {
  const errors: TransformErrors = { rows: {} };
  if (inputs.length === 0) errors.inputs = "Pick at least one batch you used";
  if (inputs.length > MAX_INPUTS) errors.inputs = `Pick at most ${MAX_INPUTS} batches`;
  if (!siteId) errors.site = "Choose the site where this happened";
  if (rows.length === 0) errors.outputs = "Add at least one output";
  if (distinctMaterials(rows).length > MAX_OUTPUT_MATERIALS)
    errors.outputs = `Up to ${MAX_OUTPUT_MATERIALS} different materials per transformation`;
  for (const r of rows) {
    const e = { material: materialError(r.material), quantity: quantityError(r.quantity) };
    if (e.material || e.quantity) errors.rows[r.key] = e;
  }
  const failed = errors.inputs || errors.site || errors.outputs || Object.keys(errors.rows).length;
  return failed ? errors : undefined;
}
