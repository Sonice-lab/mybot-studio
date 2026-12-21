// C07 챗봇 통합 관리 — 개요 탭 (#103, F-BOT-001·F-BOT-006, API-06-02·06-07·06-09)
// 운영 상태·켜기/끄기·토큰 잔액. 설치·도메인(C08), 토큰(C09)은 탭과 버튼으로 이동
// 기본정보·디자인 수정은 C15(표시 설정 탭), PDF 교체는 P1이라 아직 없음
import { useCallback } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { ActivationControl } from '../../features/chatbot/ActivationControl';
import { BotStatusBadge } from '../../features/chatbot/BotStatusBadge';
import { BotTabs } from '../../features/chatbot/BotTabs';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { botTitle, isIssued } from '../../features/chatbot/chatbotFormat';
import { WalletSummary } from '../../features/chatbot/WalletSummary';
import '../../features/chatbot/chatbot.css';

export function C07BotManagePage() {
  const { botId = '' } = useParams();
  const load = useCallback(() => chatbotApi.get(botId), [botId]);
  const { state, reload, update } = useLoad(
    load,
    '챗봇 정보를 불러오지 못했습니다.',
  );

  return (
    <section className="bot-page">
      <p>
        <Link to={paths.C01}>← 내 챗봇</Link>
      </p>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView
          message={
            state.httpStatus === 404
              ? '챗봇을 찾을 수 없습니다.'
              : state.message
          }
          onRetry={state.httpStatus === 404 ? undefined : reload}
        />
      )}
      {state.status === 'ready' && (
        <>
          <header className="bot-page__header bot-page__header--row">
            <span className="bot-avatar bot-avatar--large" aria-hidden="true">
              🤖
            </span>
            <div>
              <h1>{botTitle(state.data)}</h1>
              {state.data.siteName && (
                <p className="bot-muted">{state.data.siteName}</p>
              )}
            </div>
            <BotStatusBadge bot={state.data} />
          </header>

          <BotTabs botId={state.data.id} />

          {!isIssued(state.data) && (
            <p className="bot-notice" role="status">
              최초 승인이 끝나기 전에는 설치 코드와 토큰 충전을 사용할 수
              없습니다.
            </p>
          )}

          <div className="bot-grid bot-grid--two">
            <article className="bot-card">
              <h2>운영 상태</h2>
              <p>
                <BotStatusBadge bot={state.data} />
              </p>
              <p className="bot-muted">
                {state.data.refundBlocked
                  ? '환불이 진행 중이라 챗봇을 켜거나 끌 수 없습니다.'
                  : '꺼 두어도 토큰 충전은 할 수 있습니다. 충전 뒤에도 꺼진 상태는 유지됩니다.'}
              </p>
              <ActivationControl bot={state.data} onChanged={update} />
            </article>

            <article className="bot-card">
              <h2>토큰 잔액</h2>
              <p>
                <WalletSummary botId={state.data.id} />
              </p>
              <p className="bot-muted">정상 답변 1건마다 1개를 사용합니다.</p>
              {isIssued(state.data) ? (
                <Link
                  className="button"
                  to={generatePath(paths.C09, { botId: state.data.id })}
                >
                  토큰 관리
                </Link>
              ) : (
                <button type="button" className="button" disabled>
                  토큰 관리
                </button>
              )}
            </article>

            <article className="bot-card">
              <h2>설치 코드·허용 도메인</h2>
              <p className="bot-muted">
                고객 사이트에 붙일 코드를 복사하고, 챗봇을 보여 줄 사이트를
                등록합니다.
              </p>
              {isIssued(state.data) ? (
                <Link
                  className="button button--primary"
                  to={generatePath(paths.C08, { botId: state.data.id })}
                >
                  설치 및 도메인
                </Link>
              ) : (
                <button type="button" className="button" disabled>
                  설치 및 도메인
                </button>
              )}
            </article>
          </div>
        </>
      )}
    </section>
  );
}
