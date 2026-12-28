// C01 "내 챗봇 공방" 카드 한 장: 이름·운영 상태·잔액·켜기/끄기·충전·상세 이동
import { useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ActivationControl } from './ActivationControl';
import { BotStatusBadge } from './BotStatusBadge';
import { botTitle, isIssued } from './chatbotFormat';
import { WalletSummary } from './WalletSummary';
import type { BotView } from './types';


function positionCaption(caption: HTMLElement) {
  const text = caption.firstElementChild;
  if (!text) return;
  const { left } = caption.getBoundingClientRect();
  const rightLimit = document.documentElement.clientWidth - 12;
  const offset = Math.min(0, Math.max(12 - left, rightLimit - left - text.scrollWidth));
  caption.style.setProperty('--caption-offset', `${offset}px`);
  caption.style.setProperty('--caption-limit', `${rightLimit - left - offset}px`);
}

const captionEvents = {
  onMouseEnter: (event: React.MouseEvent<HTMLElement>) => positionCaption(event.currentTarget),
  onFocus: (event: React.FocusEvent<HTMLElement>) => positionCaption(event.currentTarget),
};

export function BotCard({ initial }: { initial: BotView }) {
  const [bot, setBot] = useState(initial);
  const botId = bot.id;
  const name = botTitle(bot);
  const ended = bot.lifecycle === 'REVOKED';

  return (
    <li className={`bot-card bot-card--summary${ended ? ' bot-card--ended' : ''}`}>
      <div className="bot-card__head">
        <div className="bot-card__title">
          <div className="bot-card__name">
            <h2 className="bot-card__caption" tabIndex={0} {...captionEvents}>
              <span>{name}</span>
              <span aria-hidden="true">{name}</span>
            </h2>
            {!ended && <BotStatusBadge bot={bot} />}
          </div>
          {bot.siteName && (
            <p className="bot-muted bot-card__caption" tabIndex={0} {...captionEvents}>
              <span>{bot.siteName}</span>
              <span aria-hidden="true">{bot.siteName}</span>
            </p>
          )}
        </div>
      </div>

      {ended && (
        <>
          <p className="bot-card__ended-message">해당 챗봇은 사용 종료되었습니다.</p>
          <Link
            className="button bot-card__usage"
            to={generatePath(paths.C09, { botId })}
          >
            토큰 사용량 확인
          </Link>
        </>
      )}
      {isIssued(bot) && (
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
            <Link
              className="button"
              to={`${paths.C10}?botId=${encodeURIComponent(botId)}`}
            >
              토큰 충전
            </Link>
          </div>
          <div className="bot-card__actions bot-card__actions--secondary">
            <ActivationControl bot={bot} onChanged={setBot} />
          </div>
        </>
      )}
    </li>
  );
}
