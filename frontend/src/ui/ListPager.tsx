import { button } from "./controls";

type Props = { page: number; size: number; total: number; onPage: (page: number) => void };

/** Footer of a paged list; `page` is zero-based, `total` counts results. */
export function ListPager({ page, size, total, onPage }: Props) {
  const first = Math.min(page * size + 1, total);
  const last = Math.min((page + 1) * size, total);
  return (
    <div className="flex items-center justify-between border-t border-hairline px-5 py-3 text-sm text-text-muted">
      <span>{total === 0 ? "0 results" : `${first} to ${last} of ${total}`}</span>
      <div className="flex gap-2">
        <button
          type="button"
          className={button.small}
          disabled={page === 0}
          onClick={() => onPage(page - 1)}
        >
          Previous
        </button>
        <button
          type="button"
          className={button.small}
          disabled={(page + 1) * size >= total}
          onClick={() => onPage(page + 1)}
        >
          Next
        </button>
      </div>
    </div>
  );
}
