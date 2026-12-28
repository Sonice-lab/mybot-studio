import { useAdminPaymentPageSize } from './useAdminPaymentPageSize';
import { Pagination } from '../../shared/ui/Pagination';
import { useCursorPages } from '../../shared/hooks/useCursorPages';
// O08 환불 목록 (#31, F-REF-002, API-07-02)
// 상태·유형 필터는 주소(?status=&kind=)에 둠 → 대시보드 "환불 대기" 카드 링크로 바로 들어올 수 있음
// 필터가 바뀌면 커서 없이 첫 페이지부터 (API 2장 "필터 변경 시 cursor 초기화")
// 행 클릭과 상세 보기 버튼으로 O09로 이동
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 이 화면의 배치(O08RefundListPage.css). 좁은 화면에서는 표를 가로로 넘겨 봄
import { useCallback, type MouseEvent } from 'react';
import { generatePath, Link, useNavigate, useSearchParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { refundApi } from '../../features/refund/refundApi';
import {
  formatDateTime,
  formatWon,
  KIND_LABELS,
  kindLabel,
  STATUS_LABELS,
  statusLabel,
} from '../../features/refund/refundFormat';
import '../../shared/ui/screen.css';
import './O08RefundListPage.css';

const REASON_PREVIEW = 40;

function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 400)
      return '필터 값이 올바르지 않습니다. 필터를 다시 선택해 주세요.';
    return error.message; // 401은 apiClient가 처리, 403은 서버 문구
  }
  return '환불 목록을 불러오지 못했습니다.';
}

// 알려진 값만 서버로 보냄 (주소에 엉뚱한 값이 있으면 "전체"로)
function knownOrNull(
  value: string | null,
  labels: Record<string, string>,
): string | null {
  return value && value in labels ? value : null;
}

function shorten(text: string): string {
  return text.length <= REASON_PREVIEW
    ? text
    : `${text.slice(0, REASON_PREVIEW)}…`;
}

export function O08RefundListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const status = knownOrNull(searchParams.get('status'), STATUS_LABELS);
  const kind = knownOrNull(searchParams.get('kind'), KIND_LABELS);

  const load = useCallback(
    (cursor?: string) => refundApi.list({ status, kind, cursor }),
    [status, kind],
  );
  const pageSize = useAdminPaymentPageSize();
  const { state, more, reload, pagination } = useCursorPages(load, pageSize, toMessage);

  const changeFilter = (name: 'status' | 'kind', value: string) => {
    setSearchParams((prev) => {
      const next = new URLSearchParams(prev);
      if (value) next.set(name, value);
      else next.delete(name);
      return next;
    });
  };

  const openDetail = (
    event: MouseEvent<HTMLTableRowElement>,
    detailPath: string,
  ) => {
    if ((event.target as HTMLElement).closest('a')) return;
    if (window.getSelection()?.toString()) return;
    navigate(detailPath);
  };

  return (
    <section className="screen o08">
      <header className="screen__header">
        <h1>환불 요청 목록</h1>
        <div className="o08__filters">
          <div className="screen-field">
            <label htmlFor="o08-status">상태</label>
            <select
              id="o08-status"
              value={status ?? ''}
              onChange={(e) => changeFilter('status', e.target.value)}
            >
              <option value="">전체</option>
              {Object.entries(STATUS_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </div>
          <div className="screen-field">
            <label htmlFor="o08-kind">유형</label>
            <select
              id="o08-kind"
              value={kind ?? ''}
              onChange={(e) => changeFilter('kind', e.target.value)}
            >
              <option value="">전체</option>
              {Object.entries(KIND_LABELS).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </div>
        </div>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.error} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          {state.items.length === 0 ? (
            <EmptyView message="조건에 맞는 환불 요청이 없습니다." />
          ) : (
            <div className="screen-card screen-table-wrap">
              <table className="screen-table screen-table--wide">
                <thead>
                  <tr>
                    <th scope="col">요청 ID</th>
                    <th scope="col">환불 유형</th>
                    <th scope="col">예상 환불액</th>
                    <th scope="col">상태</th>
                    <th scope="col">결제 건</th>
                    <th scope="col">신청일</th>
                    <th scope="col">신청 사유</th>
                    <th scope="col">상세</th>
                  </tr>
                </thead>
                <tbody>
                  {state.items.map((refund) => {
                    const detailPath = generatePath(paths.O09, {
                      refundId: refund.id,
                    });
                    return (
                      <tr
                        key={refund.id}
                        className="o08__row"
                        onClick={(event) => openDetail(event, detailPath)}
                      >
                        <td>{refund.id}</td>
                        <td>{kindLabel(refund.kind)}</td>
                        <td>{formatWon(refund.estimatedAmount)}</td>
                        <td>
                          <span className="refund-badge" data-status={refund.status}>
                            {statusLabel(refund.status)}
                          </span>
                        </td>
                        <td>{refund.items.length}건</td>
                        <td>{formatDateTime(refund.requestedAt)}</td>
                        <td className="o08__reason" title={refund.reason}>
                          {shorten(refund.reason)}
                        </td>
                        <td>
                          <Link
                            className="button"
                            to={detailPath}
                            aria-label={`환불 요청 ${refund.id} 상세 보기`}
                          >
                            상세 보기
                          </Link>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}

          {pagination && <Pagination label="환불 목록 페이지" {...pagination} />}
          {more === 'error' && (
            <p className="screen-alert" role="alert">
              목록을 더 불러오지 못했습니다. 다시 시도해 주세요.
            </p>
          )}
        </>
      )}
    </section>
  );
}
