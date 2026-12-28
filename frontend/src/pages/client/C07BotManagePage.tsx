// C07 챗봇 통합 관리 — 개요 탭 (#103, F-BOT-001·F-BOT-006, API-06-02·06-07·06-09)
// 운영 상태·켜기/끄기·토큰 잔액. 설치·도메인(C08), 토큰(C09)은 탭과 버튼으로 이동
// 기본정보·디자인 수정은 C15(표시 설정 탭), PDF 교체는 P1이라 아직 없음
import { useCallback } from 'react';
import { useLoad } from '../../shared/hooks/useLoad';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ActivationControl } from '../../features/chatbot/ActivationControl';
import { BotStatusBadge } from '../../features/chatbot/BotStatusBadge';
import { useBotManagement } from '../../features/chatbot/useBotManagement';
import { isIssued } from '../../features/chatbot/chatbotFormat';
import { WalletSummary } from '../../features/chatbot/WalletSummary';
import '../../features/chatbot/chatbot.css';

export function C07BotManagePage() {
  const { bot, update } = useBotManagement();
  return (
    <>
      {!isIssued(bot) && (
        <p className="bot-notice" role="status">
          최초 승인이 끝나기 전에는 설치 코드와 토큰 충전을 사용할 수
          없습니다.
        </p>
      )}

      <div className="bot-grid bot-overview">
        <article className="bot-card">
          <div className="bot-overview__status">
            <h2>운영 상태</h2>
            <BotStatusBadge bot={bot} />
          </div>
          <p className="bot-muted">
            {bot.refundBlocked ? (
              '환불이 진행 중이라 챗봇을 켜거나 끌 수 없습니다.'
            ) : (
              <>
                챗봇이 꺼짐 상태여도 토큰 충전은 가능합니다.
                <br />
                충전 후에도 챗봇의 운영 상태는 유지됩니다.
              </>
            )}
          </p>
          <ActivationControl
            bot={bot}
            onChanged={update}
            enableClassName="button button--primary bot-button--accent"
          />
        </article>

        <article className="bot-card">
          <h2>토큰 잔액</h2>
          <p>
            <WalletSummary botId={bot.id} />
          </p>
          <p className="bot-muted">정상 답변 1건마다 1개를 사용합니다.</p>
          {isIssued(bot) ? (
            <Link
              className="button button--primary"
              to={generatePath(paths.C09, { botId: bot.id })}
            >
              토큰 관리
            </Link>
          ) : (
            <button type="button" className="button button--primary" disabled>
              토큰 관리
            </button>
          )}
        </article>

        <article className="bot-card">
          <h2>허용 도메인</h2>
          {isIssued(bot) ? (
            <DomainSummary botId={bot.id} />
          ) : (
            <p className="bot-muted">최초 승인 후 도메인을 등록할 수 있습니다.</p>
          )}
        </article>
      </div>
    </>
  );
}

function DomainSummary({ botId }: { botId: string }) {
  const load = useCallback(() => chatbotApi.listOrigins(botId), [botId]);
  const { state, reload } = useLoad(load, '등록된 도메인을 불러오지 못했습니다.');

  if (state.status === 'loading') return <p role="status">도메인을 확인하는 중…</p>;
  if (state.status === 'error') {
    return (
      <>
        <p className="bot-error" role="alert">{state.message}</p>
        <button type="button" className="button" onClick={reload}>
          다시 시도
        </button>
      </>
    );
  }

  const count = state.data.items.length;
  return (
    <>
      <p>등록된 도메인 <strong>{count}개</strong></p>
      <p className="bot-muted">
        {count === 0
          ? '챗봇을 표시할 사이트의 주소를 등록해 주세요.'
          : '등록된 사이트에서만 챗봇이 표시됩니다.'}
      </p>
      {count === 0 && (
        <Link className="button button--primary" to={{ pathname: generatePath(paths.C08, { botId }), hash: '#origin-input' }}>
          도메인 등록
        </Link>
      )}
    </>
  );
}
