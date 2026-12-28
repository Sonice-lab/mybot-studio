// O01 운영자 대시보드 (#32, F-STAT-001, API-09-06)
// 대기 업무 카드(클릭 → 필터 걸린 목록) + 최근 대기 업무 20건
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 이 화면의 배치(O01DashboardPage.css)
import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { statusFilterLabel } from '../../features/production/adminJobListFormat';
import { statusLabel } from '../../features/refund/refundFormat';
import { dashboardApi } from '../../features/statistics/dashboardApi';
import {
  CARD_ORDER,
  PENDING_CARDS,
  detailPath,
  formatDateTime,
} from '../../features/statistics/pendingCards';
import type {
  PendingDashboardView,
  PendingWorkItem,
} from '../../features/statistics/types';
import '../../shared/ui/screen.css';
import './O01DashboardPage.css';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; data: PendingDashboardView };

function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 403) return '운영자만 볼 수 있습니다.';
    return error.message; // 401은 apiClient가 로그인 화면으로 보냄
  }
  return '대기 업무를 불러오지 못했습니다.';
}

// 제작 상태는 O02, 환불 상태는 O08 목록과 같은 문구로 표시
function workStatusLabel(item: PendingWorkItem): string {
  return PENDING_CARDS[item.card].isRefund
    ? statusLabel(item.status)
    : statusFilterLabel(item.status);
}

export function O01DashboardPage() {
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);

  // 응답이 온 뒤에만 상태를 바꿈. 화면을 떠나면 늦게 온 응답은 버림
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const data = await dashboardApi.getPending();
        if (!cancelled) setState({ status: 'ready', data });
      } catch (error) {
        if (!cancelled)
          setState({ status: 'error', message: toMessage(error) });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [reloadKey]);

  const reload = () => {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  };

  return (
    <section className="screen studio-font o01">
      <header className="screen__header">
        <div>
          <h1>운영자 대시보드</h1>
          <p className="screen__sub">
            처리가 필요한 대기 업무를 눌러 바로 이동하세요.
          </p>
        </div>
        {state.status === 'ready' && (
          <button type="button" className="button" onClick={reload}>
            새로고침
          </button>
        )}
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          <ul className="o01__cards" aria-label="대기 업무">
            {CARD_ORDER.map((card) => {
              const info = PENDING_CARDS[card];
              return (
                <li key={card}>
                  <Link className="screen-card o01__card" to={info.listPath}>
                    <span className="screen-note">{info.label}</span>
                    <span>
                      <strong className="o01__count">
                        {info.count(state.data.counts).toLocaleString('ko-KR')}
                      </strong>
                      건
                    </span>
                  </Link>
                </li>
              );
            })}
          </ul>

          <section className="o01__recent" aria-labelledby="o01-recent">
            <div className="o01__recent-head">
              <h2 id="o01-recent">최근 대기 업무</h2>
              <div className="o01__recent-actions">
                <Link className="button" to={paths.O02}>
                  제작 목록
                </Link>
                <Link className="button" to={paths.O08}>
                  환불 목록
                </Link>
              </div>
            </div>
            {state.data.workItems.length === 0 ? (
              <EmptyView message="처리할 대기 업무가 없습니다." />
            ) : (
              <div className="screen-card screen-table-wrap">
                <table className="screen-table o01__table">
                  <thead>
                    <tr>
                      <th scope="col">대상</th>
                      <th scope="col">업무</th>
                      <th scope="col">현재 상태</th>
                      <th scope="col">들어온 시각</th>
                    </tr>
                  </thead>
                  <tbody>
                    {state.data.workItems.map((item) => (
                      <tr key={`${item.card}-${item.targetId}`}>
                        <td>
                          <Link to={detailPath(item.card, item.targetId)}>
                            {PENDING_CARDS[item.card].isRefund
                              ? '환불'
                              : '제작'}{' '}
                            #{item.targetId}
                          </Link>
                        </td>
                        <td>{PENDING_CARDS[item.card].label}</td>
                        <td>{workStatusLabel(item)}</td>
                        <td>{formatDateTime(item.createdAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </section>
  );
}
