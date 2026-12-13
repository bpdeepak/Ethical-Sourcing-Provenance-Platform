export const LIST_LIMIT = 100;

/** Lists that read one page of 100 say so instead of silently dropping older assets. */
export function TruncatedNotice({ shown, total }: { shown: number; total: number }) {
  if (total <= shown) return null;
  return (
    <p role="status" className="px-5 py-3 text-sm text-text-muted">
      Showing the newest {shown} of {total}
    </p>
  );
}
