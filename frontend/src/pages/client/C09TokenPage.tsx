// C09 토큰 관리 (#29, F-TOK-005, API-06-09·06-10)
// 지갑과 첫 이력은 동시에 요청, 이력은 "더 보기"로 30건씩 이어 붙임
// 챗봇 이름과 챗봇 관리 탭(개요·설치·토큰·표시)을 같이 보여 줌. 충전 직후에는 C10이 넘긴 안내를 표시
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 챗봇 탭(chatbot.css)
import { useEffect, useState } from 'react';
import { generatePath, Link, useLocation, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { BotTabs } from '../../features/chatbot/BotTabs';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { botTitle } from '../../features/chatbot/chatbotFormat';
import '../../features/chatbot/chatbot.css';
import { DailyUsageChart } from '../../features/token/DailyUsageChart';
import {
  formatDateTime,
  ledgerLabel,
  ledgerQuantity,
} from '../../features/token/ledgerFormat';
import { tokenApi } from '../../features/token/tokenApi';
import type { LedgerView, WalletView } from '../../features/token/types';
import '../../shared/ui/screen.css';

type PageState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | {
      status: 'ready';
      botName: string | null;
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
  const location = useLocation();
  // 충전 직후 C10이 넘긴 안내 ("토큰 500개를 충전했습니다.")
  const [notice, setNotice] = useState<string | null>(
    (location.state as { notice?: string } | null)?.notice ?? null,
  );
  const [state, setState] = useState<PageState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [more, setMore] = useState<'idle' | 'loading' | 'error'>('idle');

  // 응답이 온 뒤에만 상태를 바꿈. 다른 챗봇으로 이동하면 늦게 온 옛 응답은 버림
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const [wallet, ledger, bot] = await Promise.all([
          tokenApi.getWallet(botId),
          tokenApi.getLedger(botId),
          // 이름 조회 실패는 토큰 화면을 막지 않음
          chatbotApi.get(botId).catch(() => null),
        ]);
        if (!cancelled) {
          setState({
            status: 'ready',
            botName: bot ? botTitle(bot) : null,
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
    <section className="screen">
      <p>
        <Link to={generatePath(paths.C07, { botId })}>← 챗봇 상세</Link>
      </p>
      <header className="screen__header">
        <div>
          <h1>
            {state.status === 'ready' && state.botName
              ? `${state.botName} · 토큰`
              : '토큰 관리'}
          </h1>
        </div>
        <p className="screen__actions">
          <Link
            className="button button--primary"
            to={`${paths.C10}?botId=${encodeURIComponent(botId)}`}
          >
            충전
          </Link>
          <Link className="button" to={paths.C11}>
            결제 내역
          </Link>
        </p>
      </header>

      <BotTabs botId={botId} />

      {notice && (
        <p className="screen-status" role="status">
          {notice}{' '}
          <button
            type="button"
            className="button"
            onClick={() => setNotice(null)}
          >
            닫기
          </button>
        </p>
      )}

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
      )}
      {state.status === 'ready' && (
        <>
          <div className="screen-card">
            <h2>잔액</h2>
            <dl className="screen-dl">
              <dt>사용 가능</dt>
              <dd>
                <strong>{count(state.wallet.available)}</strong> (기본{' '}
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
            <p className="screen-note">
              정상 답변 1건마다 토큰 1개를 사용합니다. 답변을 준비하는 동안
              1개를 예약해 두고, 답변에 실패하면 돌려받습니다.
            </p>
          </div>

          <div className="screen-card">
            <h2>최근 30일 사용량</h2>
            <DailyUsageChart botId={botId} />
          </div>

          <div className="screen-card">
            <h2>이력</h2>
            {state.items.length === 0 ? (
              <EmptyView message="아직 토큰 이력이 없습니다." />
            ) : (
              <div className="screen-table-wrap">
                <table className="screen-table">
                  <thead>
                    <tr>
                      <th scope="col">일시</th>
                      <th scope="col">내용</th>
                      <th scope="col" className="screen-num">
                        수량
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {state.items.map((item) => (
                      <tr key={item.id}>
                        <td>{formatDateTime(item.createdAt)}</td>
                        <td>{ledgerLabel(item.type)}</td>
                        <td className="screen-num">{ledgerQuantity(item)}</td>
                      </tr>
                    ))}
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
                이력을 더 불러오지 못했습니다. 다시 시도해 주세요.
              </p>
            )}
          </div>
        </>
      )}
    </section>
  );
}
