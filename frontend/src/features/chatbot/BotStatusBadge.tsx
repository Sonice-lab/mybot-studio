import { botStatus } from './chatbotFormat';
import type { BotView } from './types';

// 색만으로 구분하지 않도록 점(●)과 글자를 같이 보여 줌
export function BotStatusBadge({ bot }: { bot: BotView }) {
  const { label, tone } = botStatus(bot);
  return (
    <span className={`bot-badge bot-badge--${tone}`}>
      <span aria-hidden="true">●</span> {label}
    </span>
  );
}
