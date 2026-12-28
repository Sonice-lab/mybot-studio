import { useCallback, useState } from 'react';
import { useCursorPages } from '../../shared/hooks/useCursorPages';
import { chatbotApi } from '../chatbot/chatbotApi';
import { paymentApi } from './paymentApi';
import { toPaymentListError } from './paymentFormat';

// 발급된 챗봇의 사이트명을 결제 항목과 연결한다.
async function loadBotNames(): Promise<Record<string, string>> {
  try {
    const page = await chatbotApi.list();
    const names: Record<string, string> = {};
    for (const bot of page.items) {
      names[bot.id] = bot.siteName?.trim() || '—';
    }
    return names;
  } catch {
    return {}; // 이름 조회 실패는 결제 내역 표시를 막지 않음
  }
}

export function usePaymentHistory(pageSize: number) {
  const [botNames, setBotNames] = useState<Record<string, string>>({});
  const load = useCallback(async (cursor?: string) => {
    if (cursor) return paymentApi.list(cursor);
    const [batch, names] = await Promise.all([paymentApi.list(), loadBotNames()]);
    setBotNames(names);
    return batch;
  }, []);

  return { ...useCursorPages(load, pageSize, toPaymentListError), botNames };
}
