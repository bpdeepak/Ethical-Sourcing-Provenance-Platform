import { Check, Copy } from "lucide-react";
import { useState } from "react";
import { shortId } from "./format";

export function AssetId({ id }: { id: string }) {
  return (
    <span className="inline-flex items-center gap-0.5">
      <code className="font-mono text-sm text-text-2" title={id}>
        {shortId(id)}
      </code>
      <CopyAssetId id={id} />
    </span>
  );
}

export function CopyAssetId({ id }: { id: string }) {
  const [copied, setCopied] = useState(false);
  const short = shortId(id);

  async function copy() {
    await navigator.clipboard.writeText(id);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  }

  return (
    <button
      type="button"
      onClick={() => void copy().catch(() => setCopied(false))}
      aria-label={`${copied ? "Copied" : "Copy"} asset id ${short}`}
      className="grid size-6 place-items-center rounded-control text-text-muted hover:bg-muted hover:text-text"
    >
      {copied ? (
        <Check className="size-4" strokeWidth={1.5} aria-hidden="true" />
      ) : (
        <Copy className="size-4" strokeWidth={1.5} aria-hidden="true" />
      )}
    </button>
  );
}
