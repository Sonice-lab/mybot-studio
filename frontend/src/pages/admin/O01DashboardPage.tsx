// O01 운영자 대시보드 (#32, F-STAT-001, API-09-06)
// 대기 업무 카드(클릭 → 필터 걸린 목록) + 최근 대기 업무 20건
// 스타일: 최종 디자인 미확정이라 화면 전용 CSS 없이 공통(index.css)만 사용
import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { dashboardApi } from '../../features/statistics/dashboardApi';
import {
  CARD_ORDER,
  PENDING_CARDS,
  detailPath,
  formatDateTime,
} from '../../features/statistics/pendingCards';
import type { PendingDashboardView } from '../../features/statistics/types';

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
    <section>
      <h1>대시보드</h1>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          <h2>대기 업무</h2>
          <ul>
            {CARD_ORDER.map((card) => {
              const info = PENDING_CARDS[card];
              return (
                <li key={card}>
                  <Link to={info.listPath}>
                    {info.label}{' '}
                    {info.count(state.data.counts).toLocaleString('ko-KR')}건
                  </Link>
                </li>
              );
            })}
          </ul>
          <p>
            <button type="button" className="button" onClick={reload}>
              새로고침
            </button>
          </p>

          <h2>최근 대기 업무</h2>
          {state.data.workItems.length === 0 ? (
            <EmptyView message="처리할 대기 업무가 없습니다." />
          ) : (
            <table>
              <thead>
                <tr>
                  <th scope="col">업무</th>
                  <th scope="col">대상</th>
                  <th scope="col">들어온 시각</th>
                </tr>
              </thead>
              <tbody>
                {state.data.workItems.map((item) => (
                  <tr key={`${item.card}-${item.targetId}`}>
                    <td>{PENDING_CARDS[item.card].label}</td>
                    <td>
                      <Link to={detailPath(item.card, item.targetId)}>
                        {PENDING_CARDS[item.card].isRefund ? '환불' : '제작'} #
                        {item.targetId}
                      </Link>
                    </td>
                    <td>{formatDateTime(item.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </>
      )}
    </section>
  );
}
