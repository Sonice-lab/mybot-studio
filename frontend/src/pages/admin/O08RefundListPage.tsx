// O08 환불 목록 (#31, F-REF-002, API-07-02)
// 상태·유형 필터는 주소(?status=&kind=)에 둠 → 대시보드 "환불 대기" 카드 링크로 바로 들어올 수 있음
// 필터가 바뀌면 커서 없이 첫 페이지부터 (API 2장 "필터 변경 시 cursor 초기화")
// 표의 줄을 누르면 상세(O09)로 이동. 키보드·새 탭은 요청 번호 링크로
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 이 화면의 배치(O08RefundListPage.css). 좁은 화면에서는 표를 가로로 넘겨 봄
import { useEffect, useRef, useState, type MouseEvent } from 'react';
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
import type { RefundView } from '../../features/refund/types';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; items: RefundView[]; nextCursor: string | null };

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

  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [more, setMore] = useState<'idle' | 'loading' | 'error'>('idle');
  // 목록 "세대" 번호. 필터·재시도로 첫 페이지를 새로 읽을 때마다 1 증가
  // 더 보기 응답이 왔을 때 세대가 바뀌었으면 옛 필터의 응답이므로 버림 (리뷰 지적)
  const generationRef = useRef(0);

  // 필터가 바뀌면 첫 페이지부터. 늦게 온 옛 필터의 응답은 버림
  useEffect(() => {
    generationRef.current += 1;
    let cancelled = false;
    void (async () => {
      try {
        const page = await refundApi.list({ status, kind });
        if (!cancelled) {
          setState({
            status: 'ready',
            items: page.items,
            nextCursor: page.nextCursor,
          });
        }
      } catch (error) {
        if (!cancelled)
          setState({ status: 'error', message: toMessage(error) });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [status, kind, reloadKey]);

  const changeFilter = (name: 'status' | 'kind', value: string) => {
    setState({ status: 'loading' });
    setMore('idle');
    setSearchParams((prev) => {
      const next = new URLSearchParams(prev);
      if (value) next.set(name, value);
      else next.delete(name);
      return next;
    });
  };

  const retry = () => {
    setState({ status: 'loading' });
    setMore('idle');
    setReloadKey((key) => key + 1);
  };

  const loadMore = async () => {
    if (state.status !== 'ready' || !state.nextCursor) return;
    const generation = generationRef.current; // 누른 순간의 세대를 기억
    setMore('loading');
    try {
      const page = await refundApi.list({
        status,
        kind,
        cursor: state.nextCursor,
      });
      if (generationRef.current !== generation) return; // 그사이 필터가 바뀜 → 버림
      setState((prev) =>
        prev.status === 'ready'
          ? {
              ...prev,
              items: [...prev.items, ...page.items],
              nextCursor: page.nextCursor,
            }
          : prev,
      );
      setMore('idle');
    } catch {
      if (generationRef.current !== generation) return;
      setMore('error');
    }
  };

  // 링크를 누른 경우는 링크가 처리하고, 글자를 끌어 선택한 경우는 이동하지 않음
  const openDetail = (
    event: MouseEvent<HTMLTableRowElement>,
    detailPath: string,
  ) => {
    if ((event.target as HTMLElement).closest('a')) return;
    if (window.getSelection()?.toString()) return;
    navigate(detailPath);
  };

  return (
    <section className="screen">
      <header className="screen__header">
        <h1>환불 요청 목록</h1>
      </header>

      <div className="screen-card o08__filters">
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

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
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
                    <th scope="col" className="screen-num">
                      예상 환불액
                    </th>
                    <th scope="col">상태</th>
                    <th scope="col">결제 건</th>
                    <th scope="col">신청일</th>
                    <th scope="col">신청 사유</th>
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
                        <td>
                          <Link
                            to={detailPath}
                            aria-label={`환불 요청 ${refund.id} 상세`}
                          >
                            #{refund.id}
                          </Link>
                        </td>
                        <td>{kindLabel(refund.kind)}</td>
                        <td className="screen-num">
                          <strong>{formatWon(refund.estimatedAmount)}</strong>
                        </td>
                        <td>{statusLabel(refund.status)}</td>
                        <td>{refund.items.length}건</td>
                        <td>{formatDateTime(refund.requestedAt)}</td>
                        <td className="o08__reason" title={refund.reason}>
                          {shorten(refund.reason)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}

          {state.nextCursor && (
            <p className="screen__actions">
              <button
                type="button"
                className="button"
                disabled={more === 'loading'}
                onClick={() => void loadMore()}
              >
                {more === 'loading' ? '불러오는 중…' : '더 보기'}
              </button>
            </p>
          )}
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
