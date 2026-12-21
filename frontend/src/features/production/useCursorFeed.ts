// 커서 "더 보기" 목록 훅: 첫 페이지 로딩/오류는 상태로, 더 보기 실패는 기존 목록을 유지한 채 따로 표시
import { useEffect, useState } from 'react';
import { errorMessage } from '../../shared/hooks/useLoad';
import type { CursorPage } from './jobDetailApi';

type FeedState<T> =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | { status: 'ready'; items: T[]; nextCursor: string | null };

interface MoreState {
  pending: boolean;
  error: string | null;
}

// fetchPage는 useCallback으로 감싸서 넘김 (값이 바뀌면 처음부터 다시 불러옴)
export function useCursorFeed<T extends { id: string }>(
  fetchPage: (cursor?: string) => Promise<CursorPage<T>>,
  fallbackMessage: string,
) {
  const [state, setState] = useState<FeedState<T>>({ status: 'loading' });
  const [more, setMore] = useState<MoreState>({ pending: false, error: null });
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    let cancelled = false;
    fetchPage().then(
      (page) => {
        if (!cancelled)
          setState({
            status: 'ready',
            items: page.items,
            nextCursor: page.nextCursor,
          });
      },
      (error: unknown) => {
        if (!cancelled)
          setState({
            status: 'error',
            message: errorMessage(error, fallbackMessage),
          });
      },
    );
    return () => {
      cancelled = true;
    };
  }, [fetchPage, fallbackMessage, reloadKey]);

  const reload = () => {
    setState({ status: 'loading' });
    setMore({ pending: false, error: null });
    setReloadKey((key) => key + 1);
  };

  const loadMore = async () => {
    if (state.status !== 'ready' || !state.nextCursor || more.pending) return;
    setMore({ pending: true, error: null });
    try {
      const page = await fetchPage(state.nextCursor);
      setState((current) => {
        if (current.status !== 'ready') return current;
        const known = new Set(current.items.map((item) => item.id));
        return {
          status: 'ready',
          items: [
            ...current.items,
            ...page.items.filter((item) => !known.has(item.id)),
          ],
          nextCursor: page.nextCursor,
        };
      });
      setMore({ pending: false, error: null });
    } catch (error) {
      setMore({ pending: false, error: errorMessage(error, fallbackMessage) });
    }
  };

  return { state, more, reload, loadMore };
}
