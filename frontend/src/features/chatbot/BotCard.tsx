// C01 "내 챗봇 공방" 카드 한 장: 이름·운영 상태·잔액·켜기/끄기·설치 코드 복사·상세 이동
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
    <li className="bot-card">
      <div className="bot-card__head">
        <span className="bot-avatar" aria-hidden="true">
          🤖
        </span>
        <div className="bot-card__title">
          <h2>{botTitle(bot)}</h2>
          {bot.siteName && <p className="bot-muted">{bot.siteName}</p>}
        </div>
        <BotStatusBadge bot={bot} />
      </div>

      <dl className="bot-facts">
        <dt>토큰 잔액</dt>
        <dd>
          <WalletSummary botId={botId} />
        </dd>
      </dl>

      <div className="bot-card__actions">
        <Link
          className="button button--primary"
          to={generatePath(paths.C07, { botId })}
        >
          관리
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
        <ActivationControl bot={bot} onChanged={setBot} />
      </div>
      <p className="bot-copy-result" role="status">
        {copy === 'done' && '설치 코드를 복사했습니다.'}
        {copy === 'failed' && copyError}
      </p>
    </li>
  );
}
