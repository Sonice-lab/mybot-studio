import './pagination.css';

const PAGE_BUTTON_COUNT = 5;

// 번호 버튼은 5개씩 한 묶음: 1~5, 6~10, 11~15 …  현재 페이지가 속한 묶음의 첫 번호
function blockStart(page: number): number {
  return Math.floor((page - 1) / PAGE_BUTTON_COUNT) * PAGE_BUTTON_COUNT + 1;
}

// 현재 묶음의 번호 버튼 목록 (마지막 묶음은 totalPages까지만)
function pageNumbers(page: number, totalPages: number): number[] {
  const start = blockStart(page);
  const end = Math.min(start + PAGE_BUTTON_COUNT - 1, totalPages);
  return end < start ? [] : Array.from({ length: end - start + 1 }, (_, index) => start + index);
}

interface PaginationProps {
  label: string;
  page: number;
  totalPages: number;
  onChange: (page: number) => void;
  pending?: boolean;
  byBlock?: boolean;
}

export function Pagination({
  label,
  page,
  totalPages,
  onChange,
  pending = false,
  byBlock = false,
}: PaginationProps) {
  if (page === 1 && totalPages <= 1) return null;

  const start = blockStart(page);
  const previous = byBlock ? start - PAGE_BUTTON_COUNT : page - 1;
  const next = byBlock ? start + PAGE_BUTTON_COUNT : page + 1;

  return (
    <nav className="list-pager" aria-label={label} aria-busy={pending}>
      <button
        type="button"
        className="button"
        disabled={pending || previous < 1}
        onClick={() => onChange(previous)}
      >
        이전
      </button>
      <ol className="list-pager__list">
        {pageNumbers(page, Math.max(1, totalPages)).map((number) => (
          <li key={number}>
            <button
              type="button"
              className={number === page ? 'list-pager__page list-pager__page--current' : 'list-pager__page'}
              aria-label={number + '페이지'}
              aria-current={number === page ? 'page' : undefined}
              disabled={pending}
              onClick={() => {
                if (number !== page) onChange(number);
              }}
            >
              {number}
            </button>
          </li>
        ))}
      </ol>
      <button
        type="button"
        className="button"
        disabled={pending || next > totalPages}
        onClick={() => onChange(next)}
      >
        {pending ? '불러오는 중…' : '다음'}
      </button>
    </nav>
  );
}
