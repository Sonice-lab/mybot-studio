import { useOutletContext } from 'react-router';
import type { BotView } from './types';

export function useBotManagement() {
  return useOutletContext<{ bot: BotView; update: (bot: BotView) => void }>();
}
