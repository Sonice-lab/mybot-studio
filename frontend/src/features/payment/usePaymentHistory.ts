// C11 결제 내역 조회 상태: 첫 페이지 + 더 보기 + 새로고침
// 새로고침 때마다 세대 번호를 올려, 늦게 도착한 이전 "더 보기" 응답은 버림 (O08 목록과 같은 방식)
import { useCallback, useEffect, useRef, useState } from 'react';
import { chatbotApi } from '../chatbot/chatbotApi';
import { paymentApi, type PaymentView } from './paymentApi';
import { toPaymentListError, type PaymentListError } from './paymentFormat';

export type PaymentHistoryState =
  | { status: 'loading' }
  | { status: 'error'; error: PaymentListError }
  | { status: 'ready'; items: PaymentView[]; nextCursor: string | null };

export type MoreState = 'idle' | 'loading' | 'error';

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

function mergeById(
  current: PaymentView[],
  incoming: PaymentView[],
): PaymentView[] {
  const known = new Set(current.map((item) => item.id));
  return [...current, ...incoming.filter((item) => !known.has(item.id))];
}

export function usePaymentHistory() {
  const [state, setState] = useState<PaymentHistoryState>({
    status: 'loading',
  });
  const [botNames, setBotNames] = useState<Record<string, string>>({});
  const [more, setMore] = useState<MoreState>('idle');
  const [reloadKey, setReloadKey] = useState(0);
  const generationRef = useRef(0);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const [paymentResult, names] = await Promise.all([
        paymentApi.list().then(
          (page) => ({ page }),
          (error: unknown) => ({ error }),
        ),
        loadBotNames(),
      ]);
      if (cancelled) return;
      if ('page' in paymentResult) {
        setBotNames(names);
        setState({
          status: 'ready',
          items: paymentResult.page.items,
          nextCursor: paymentResult.page.nextCursor,
        });
      } else {
        setState({
          status: 'error',
          error: toPaymentListError(paymentResult.error),
        });
      }
    })();
    return () => {
      cancelled = true;
      generationRef.current += 1;
    };
  }, [reloadKey]);

  // 새로고침·다시 시도: 첫 페이지부터
  const reload = useCallback(() => {
    generationRef.current += 1;
    setState({ status: 'loading' });
    setMore('idle');
    setReloadKey((key) => key + 1);
  }, []);

  const loadMore = useCallback(async () => {
    if (state.status !== 'ready' || !state.nextCursor || more === 'loading')
      return;
    const generation = generationRef.current;
    setMore('loading');
    try {
      const page = await paymentApi.list(state.nextCursor);
      if (generationRef.current !== generation) return; // 그사이 새로고침됨 → 버림
      setState((prev) =>
        prev.status === 'ready'
          ? {
              status: 'ready',
              items: mergeById(prev.items, page.items),
              nextCursor: page.nextCursor,
            }
          : prev,
      );
      setMore('idle');
    } catch {
      if (generationRef.current !== generation) return;
      setMore('error');
    }
  }, [state, more]);

  return { state, botNames, more, reload, loadMore };
}
