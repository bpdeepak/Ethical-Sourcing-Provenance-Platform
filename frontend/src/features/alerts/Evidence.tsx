import { Link } from "@tanstack/react-router";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";
import { CopyAssetId } from "@/ui/AssetId";
import { cardClass } from "@/ui/controls";
import { formatDate, formatQuantity, materialLabel, shortId } from "@/ui/format";
import type { Alert } from "./queries";

type Values = Record<string, unknown>;
type Read = { keys: string[]; body: ReactNode };

const text = (v: unknown) => (typeof v === "string" && v !== "" ? v : undefined);
const num = (v: unknown) => (typeof v === "number" && Number.isFinite(v) ? v : undefined);
const decimal = (v: unknown) =>
  text(v) !== undefined && Number.isFinite(Number(v)) ? Number(v) : undefined;

/** Each reader returns null when the evidence is not the shape it expects. */
const readers: Record<Alert["ruleType"], (e: Values) => Read | null> = {
  YIELD_EXCEEDED: readYield,
  TRUST_SCORE_BELOW: (e) => {
    const [previous, now, threshold] = [num(e.previous), num(e.now), num(e.threshold)];
    if (previous === undefined || now === undefined || threshold === undefined) return null;
    return {
      keys: ["previous", "now", "threshold"],
      body: (
        <Sentence>
          The trust score fell from {previous} to {now}, below the threshold of {threshold}.
        </Sentence>
      ),
    };
  },
  SUPPLIER_BANNED: (e) => {
    const reason = text(e.reason);
    if (!reason) return null;
    return { keys: ["reason"], body: <Sentence>The supplier was banned: {reason}</Sentence> };
  },
  CERTIFICATE_EXPIRING: (e) => {
    const [id, standard, validTo] = [text(e.certificateId), text(e.standard), text(e.validTo)];
    const days = num(e.withinDays);
    if (!id || !standard || !validTo || days === undefined) return null;
    if (!/^\d{4}-\d{2}-\d{2}$/.test(validTo) || Number.isNaN(Date.parse(validTo))) return null;
    return {
      keys: ["certificateId", "standard", "validTo", "withinDays"],
      body: (
        <Sentence>
          The {standard} certificate <code className="font-mono">{shortId(id)}</code> expires on{" "}
          {formatDate(validTo)}, within {days} days.
        </Sentence>
      ),
    };
  },
};

function readYield(e: Values): Read | null {
  const [input, output] = [decimal(e.inputTotal), decimal(e.outputTotal)];
  const [maxYield, tolerance] = [decimal(e.maxYield), decimal(e.tolerancePercent)];
  const [inputUnit, outputUnit] = [text(e.inputUnit), text(e.outputUnit)];
  if (input === undefined || output === undefined || !inputUnit || !outputUnit) return null;
  if (maxYield === undefined || tolerance === undefined) return null;

  const material = text(e.material) && materialLabel(String(e.material)).toLowerCase();
  const materialTotal = material ? decimal(e.materialTotal) : undefined;
  // A material's limit is only comparable with that material's total, which older violations lack.
  const unknown = material !== undefined && materialTotal === undefined;
  const recorded = materialTotal ?? output;

  // The units may differ, so every sum is in the output unit.
  const reference = input * maxYield;
  const extra = (reference * tolerance) / 100;
  const allowed = reference + extra;
  const out = (value: number) => formatQuantity(value, outputUnit);
  return {
    keys: [
      "inputTotal",
      "outputTotal",
      "maxYield",
      "tolerancePercent",
      "inputUnit",
      "outputUnit",
      "material",
      "materialTotal",
      "outputAssetIds",
    ],
    body: (
      <>
        <Sentence>
          {formatQuantity(input, inputUnit)} of inputs became {out(recorded)} of{" "}
          {unknown ? "output" : (material ?? "output")}
          {unknown
            ? `. This rule allows ${out(allowed)} of ${material}.`
            : `, ${out(recorded - allowed)} more than the ${out(allowed)} this rule allows.`}
        </Sentence>
        <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-2 text-sm">
          <Sum label={`Reference yield, at most ${maxYield} ${outputUnit} per ${inputUnit}`}>
            {out(reference)}
          </Sum>
          <Sum label={`Tolerance, ${tolerance} %`}>{out(extra)}</Sum>
          <Sum label="Allowed" total>
            {out(allowed)}
          </Sum>
          <Sum label={unknown ? "Recorded, all outputs" : "Recorded"}>{out(recorded)}</Sum>
          {materialTotal !== undefined && output > materialTotal && (
            <Sum label="All outputs">{out(output)}</Sum>
          )}
        </dl>
      </>
    ),
  };
}

function Sentence({ children }: { children: ReactNode }) {
  return <p className="text-md">{children}</p>;
}

function Sum({ label, total, children }: { label: string; total?: boolean; children: ReactNode }) {
  const rule = total && "border-t border-hairline pt-2";
  return (
    <>
      <dt className={cn("text-text-muted", rule)}>{label}</dt>
      <dd className={cn("text-right font-mono", rule)}>{children}</dd>
    </>
  );
}

/** One violation as a sentence; anything the sentence does not cover is listed as text. */
export function Evidence({
  ruleType,
  evidence,
}: {
  ruleType: Alert["ruleType"];
  evidence: Values;
}) {
  const read = readers[ruleType]?.(evidence);
  const rest = Object.entries(evidence).filter(([key]) => !read?.keys.includes(key));
  return (
    <div className="flex flex-col gap-3">
      {read?.body}
      {rest.length > 0 && (
        <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
          {rest.map(([key, value]) => (
            <div key={key} className="contents">
              <dt className="text-text-muted">{key}</dt>
              <dd className="break-all">
                {typeof value === "string" ? value : JSON.stringify(value)}
              </dd>
            </div>
          ))}
        </dl>
      )}
    </div>
  );
}

/** The batches the violations name, and everything the supplier made. */
export function AffectedBatches({ alert }: { alert: Alert }) {
  const ids = [
    ...new Set(
      (alert.violations ?? []).flatMap(({ evidence: { outputAssetIds } }) =>
        Array.isArray(outputAssetIds) ? outputAssetIds.filter((id) => text(id) !== undefined) : [],
      ) as string[],
    ),
  ];
  return (
    <section className={`${cardClass} flex flex-col gap-3 p-5`} aria-labelledby="batches">
      <div className="flex items-center justify-between gap-4">
        <h2 id="batches" className="font-medium">
          Affected batches
        </h2>
        {ids.length > 0 && (
          <span className="text-sm text-text-muted">
            {ids.length} {ids.length === 1 ? "batch" : "batches"}
          </span>
        )}
      </div>
      {ids.length > 0 && (
        <>
          <ul className="divide-y divide-hairline">
            {ids.map((id) => (
              <li key={id} className="flex items-center justify-between gap-4 py-2">
                <Link
                  to="/assets/$assetId"
                  params={{ assetId: id }}
                  className="font-medium text-accent-ink hover:underline"
                >
                  Batch <span className="font-mono">{shortId(id)}</span>
                </Link>
                <CopyAssetId id={id} />
              </li>
            ))}
          </ul>
          <p className="text-sm text-text-muted">Open a batch to see where it went next.</p>
        </>
      )}
      <Link
        to="/assets"
        search={{ madeBy: alert.supplierId }}
        className="w-fit font-medium text-accent-ink hover:underline"
      >
        All batches made by this supplier
      </Link>
    </section>
  );
}
