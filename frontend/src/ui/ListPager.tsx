import { button } from "./controls";

type Props = {
  page: number;
  size: number;
  /** Absent while unknown. */
  total?: number;
  onPage: (page: number) => void;
};

/** Footer of a paged list; `page` is zero-based, `total` counts results. */
export function ListPager({ page, size, total, onPage }: Props) {
  const lastPage = total === undefined ? page : Math.max(Math.ceil(total / size) - 1, 0);
  let range = "";
  if (page > lastPage) range = "Nothing on this page";
  else if (total === 0) range = "0 results";
  else if (total) range = `${page * size + 1} to ${Math.min((page + 1) * size, total)} of ${total}`;
  return (
    <div className="flex items-center justify-between border-t border-hairline px-5 py-3 text-sm text-text-muted">
      <span>{range}</span>
      <div className="flex gap-2">
        <button
          type="button"
          className={button.small}
          disabled={page === 0}
          onClick={() => onPage(Math.min(page - 1, lastPage))}
        >
          Previous
        </button>
        <button
          type="button"
          className={button.small}
          disabled={page >= lastPage}
          onClick={() => onPage(page + 1)}
        >
          Next
        </button>
      </div>
    </div>
  );
}
