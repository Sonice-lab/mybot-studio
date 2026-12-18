// C09 토큰 관리 (#29, F-TOK-005, API-06-09·06-10)
// 지갑과 첫 이력은 동시에 요청, 이력은 "더 보기"로 30건씩 이어 붙임
// 스타일: 최종 디자인 미확정이라 화면 전용 CSS 없이 공통(index.css)만 사용
import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { DailyUsageChart } from '../../features/token/DailyUsageChart';
import {
  formatDateTime,
  ledgerLabel,
  ledgerQuantity,
} from '../../features/token/ledgerFormat';
import { tokenApi } from '../../features/token/tokenApi';
import type { LedgerView, WalletView } from '../../features/token/types';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | {
      status: 'ready';
      wallet: WalletView;
      items: LedgerView[];
      nextCursor: string | null;
    };

function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 404) return '챗봇을 찾을 수 없습니다.';
    return error.message; // 401은 apiClient가 로그인 화면으로 보냄
  }
  return '토큰 정보를 불러오지 못했습니다.';
}

function count(value: number): string {
  return `${value.toLocaleString('ko-KR')}개`;
}

export function C09TokenPage() {
  const { botId = '' } = useParams();
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [more, setMore] = useState<'idle' | 'loading' | 'error'>('idle');

  // 응답이 온 뒤에만 상태를 바꿈. 다른 챗봇으로 이동하면 늦게 온 옛 응답은 버림
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const [wallet, ledger] = await Promise.all([
          tokenApi.getWallet(botId),
          tokenApi.getLedger(botId),
        ]);
        if (!cancelled) {
          setState({
            status: 'ready',
            wallet,
            items: ledger.items,
            nextCursor: ledger.nextCursor,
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
  }, [botId, reloadKey]);

  const retry = () => {
    setState({ status: 'loading' });
    setMore('idle');
    setReloadKey((key) => key + 1);
  };

  const loadMore = async () => {
    if (state.status !== 'ready' || !state.nextCursor) return;
    setMore('loading');
    try {
      const page = await tokenApi.getLedger(botId, state.nextCursor);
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
      setMore('error');
    }
  };

  return (
    <section>
      <header>
        <h1>토큰 관리</h1>
        <p>
          <Link
            className="button button--primary"
            to={`${paths.C10}?botId=${encodeURIComponent(botId)}`}
          >
            충전
          </Link>{' '}
          <Link className="button" to={paths.C11}>
            결제 내역
          </Link>
        </p>
      </header>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
      )}
      {state.status === 'ready' && (
        <>
          <h2>잔액</h2>
          <dl>
            <dt>사용 가능</dt>
            <dd>
              {count(state.wallet.available)} (기본{' '}
              {count(state.wallet.basicAvailable)} · 충전{' '}
              {count(state.wallet.paidAvailable)})
            </dd>
            <dt>답변 준비 중 (예약)</dt>
            <dd>{count(state.wallet.reserved)}</dd>
            {state.wallet.refundLocked > 0 && (
              <>
                <dt>환불 진행 중</dt>
                <dd>{count(state.wallet.refundLocked)}</dd>
              </>
            )}
          </dl>
          <p>
            정상 답변 1건마다 토큰 1개를 사용합니다. 답변을 준비하는 동안 1개를
            예약해 두고, 답변에 실패하면 돌려받습니다.
          </p>
          <h2>최근 30일 사용량</h2>
          <DailyUsageChart botId={botId} />

          <h2>이력</h2>
          {state.items.length === 0 ? (
            <EmptyView message="아직 토큰 이력이 없습니다." />
          ) : (
            <table>
              <thead>
                <tr>
                  <th scope="col">일시</th>
                  <th scope="col">내용</th>
                  <th scope="col">수량</th>
                </tr>
              </thead>
              <tbody>
                {state.items.map((item) => (
                  <tr key={item.id}>
                    <td>{formatDateTime(item.createdAt)}</td>
                    <td>{ledgerLabel(item.type)}</td>
                    <td>{ledgerQuantity(item)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}

          {state.nextCursor && (
            <p>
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
            <p role="alert">
              이력을 더 불러오지 못했습니다. 다시 시도해 주세요.
            </p>
          )}
        </>
      )}
    </section>
  );
}
