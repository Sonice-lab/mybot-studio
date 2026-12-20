// O02 제작 작업 목록 불러오기: 첫 페이지·더 보기·새로고침
// 필터가 바뀌거나 새로고침하면 세대 번호를 올려 이전 응답을 모두 버림
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  hasNextPage,
  listFirstPages,
  listNextPages,
  mergeJobItems,
  type AdminJobListItem,
  type CursorMap,
} from './adminJobListApi';
import {
  isValidationError,
  toJobListError,
  type JobListError,
} from './adminJobListFormat';

export type MoreState = 'idle' | 'loading' | 'error';

type LoadedState =
  | { key: string; phase: 'error'; error: JobListError; canReset: boolean }
  | {
      key: string;
      phase: 'ready';
      items: AdminJobListItem[];
      cursors: CursorMap;
      more: MoreState;
    };

export type AdminJobListView =
  | { phase: 'loading' }
  | { phase: 'error'; error: JobListError; canReset: boolean }
  | {
      phase: 'ready';
      items: AdminJobListItem[];
      hasMore: boolean;
      more: MoreState;
    };

const KEY_SEPARATOR = '|';

export function useAdminJobList(statuses: readonly string[], kind: string | null) {
  const statusKey = statuses.join(KEY_SEPARATOR);
  const targets = useMemo(
    () => (statusKey ? statusKey.split(KEY_SEPARATOR) : []),
    [statusKey],
  );
  const [reloadCount, setReloadCount] = useState(0);
  const [loaded, setLoaded] = useState<LoadedState | null>(null);
  const generationRef = useRef(0);

  // 조건(상태·유형·새로고침 횟수)이 바뀌면 키가 달라져 이전 결과는 자동으로 "불러오는 중"이 됨
  const key = `${statusKey}#${kind ?? ''}#${reloadCount}`;

  useEffect(() => {
    generationRef.current += 1;
    let cancelled = false;
    void (async () => {
      try {
        const result = await listFirstPages(targets, kind);
        if (!cancelled) {
          setLoaded({
            key,
            phase: 'ready',
            items: result.items,
            cursors: result.cursors,
            more: 'idle',
          });
        }
      } catch (error) {
        if (!cancelled) {
          setLoaded({
            key,
            phase: 'error',
            error: toJobListError(error),
            canReset: isValidationError(error),
          });
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [key, targets, kind]);

  const current = loaded !== null && loaded.key === key ? loaded : null;

  let view: AdminJobListView = { phase: 'loading' };
  if (current?.phase === 'error') {
    view = { phase: 'error', error: current.error, canReset: current.canReset };
  } else if (current?.phase === 'ready') {
    view = {
      phase: 'ready',
      items: current.items,
      hasMore: hasNextPage(current.cursors),
      more: current.more,
    };
  }

  const reload = () => setReloadCount((count) => count + 1);

  const loadMore = async () => {
    if (current?.phase !== 'ready' || current.more === 'loading') return;
    if (!hasNextPage(current.cursors)) return;
    const generation = generationRef.current; // 누른 순간의 세대
    const baseCursors = current.cursors;
    const setMore = (more: MoreState) =>
      setLoaded((prev) =>
        prev && prev.key === key && prev.phase === 'ready'
          ? { ...prev, more }
          : prev,
      );
    setMore('loading');
    try {
      const result = await listNextPages(kind, baseCursors);
      if (generationRef.current !== generation) return; // 그사이 조건이 바뀜 → 버림
      setLoaded((prev) =>
        prev && prev.key === key && prev.phase === 'ready'
          ? {
              ...prev,
              items: mergeJobItems(prev.items, result.items),
              cursors: result.cursors,
              more: 'idle',
            }
          : prev,
      );
    } catch {
      if (generationRef.current !== generation) return;
      setMore('error');
    }
  };

  return { view, reload, loadMore };
}
