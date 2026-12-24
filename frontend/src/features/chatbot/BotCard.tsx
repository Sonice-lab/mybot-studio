// C01 "내 챗봇 공방" 카드 한 장: 이름·운영 상태·잔액·켜기/끄기·설치 코드 복사·충전·상세 이동
import { useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { ActivationControl } from './ActivationControl';
import { BotStatusBadge } from './BotStatusBadge';
import { botTitle, isIssued } from './chatbotFormat';
import { chatbotApi } from './chatbotApi';
import { WalletSummary } from './WalletSummary';
import type { BotView } from './types';

type CopyState = 'idle' | 'loading' | 'done' | 'failed';

export function BotCard({ initial }: { initial: BotView }) {
  const [bot, setBot] = useState(initial);
  const [copy, setCopy] = useState<CopyState>('idle');
  const [copyError, setCopyError] = useState<string | null>(null);
  const botId = bot.id;

  // 카드에서 바로 설치 코드를 복사: 누를 때 설치 코드를 받아 클립보드에 넣음
  const copyInstallCode = async () => {
    setCopy('loading');
    setCopyError(null);
    try {
      const installation = await chatbotApi.getInstallation(botId);
      await navigator.clipboard.writeText(installation.scriptCode);
      setCopy('done');
    } catch (e) {
      setCopy('failed');
      setCopyError(
        e instanceof ApiError
          ? e.message
          : '복사하지 못했습니다. 설치 화면에서 직접 복사해 주세요.',
      );
    }
  };

  return (
    <li className="bot-card bot-card--summary">
      <div className="bot-card__head">
        <div className="bot-card__title">
          <div className="bot-card__name">
            <h2>{botTitle(bot)}</h2>
            <BotStatusBadge bot={bot} />
          </div>
          {bot.siteName && <p className="bot-muted">{bot.siteName}</p>}
        </div>
      </div>

      {/* 환불로 종료된 챗봇은 기록만 보여 줌: 잔액·관리·설치·충전 없음 (#359) */}
      {bot.lifecycle === 'REVOKED' ? (
        <>
          <p>환불이 완료되어 종료된 챗봇입니다.</p>
          <div className="bot-card__actions">
            <Link className="button" to={paths.C11}>
              환불 내역 보기
            </Link>
          </div>
        </>
      ) : (
        <>
          <dl className="bot-stat">
            <dt>남은 토큰 잔액</dt>
            <dd>
              <WalletSummary botId={botId} />
            </dd>
          </dl>

          <div className="bot-card__actions">
            <Link
              className="button button--primary bot-card__main-action"
              to={generatePath(paths.C07, { botId })}
            >
              관리하기
            </Link>
            {isIssued(bot) && (
              <button
                type="button"
                className="button"
                disabled={copy === 'loading'}
                onClick={() => void copyInstallCode()}
              >
                설치 코드 복사
              </button>
            )}
            {isIssued(bot) && (
              <Link
                className="button"
                to={`${paths.C10}?botId=${encodeURIComponent(botId)}`}
              >
                토큰 충전
              </Link>
            )}
          </div>
          <ActivationControl bot={bot} onChanged={setBot} />
          <p className="bot-copy-result" role="status">
            {copy === 'done' && '설치 코드를 복사했습니다.'}
            {copy === 'failed' && copyError}
          </p>
        </>
      )}
    </li>
  );
}
