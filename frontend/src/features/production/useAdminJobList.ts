// O02 제작 작업 목록 불러오기: 첫 페이지·이전·다음
// 필터가 바뀌거나 새로고침하면 세대 번호를 올려 이전 응답을 모두 버림
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  listFirstPages,
  listNextPages,
  type AdminJobListItem,
  type AdminJobListResult,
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
      pages: AdminJobListResult[];
      pageIndex: number;
      more: MoreState;
    };

export type AdminJobListView =
  | { phase: 'loading' }
  | { phase: 'error'; error: JobListError; canReset: boolean }
  | {
      phase: 'ready';
      items: AdminJobListItem[];
      page: number;
      hasMore: boolean;
      more: MoreState;
    };

const KEY_SEPARATOR = '|';

export function useAdminJobList(
  statuses: readonly string[],
  kind: string | null,
  ownerId?: string,
) {
  const statusKey = statuses.join(KEY_SEPARATOR);
  const targets = useMemo(
    () => (statusKey ? statusKey.split(KEY_SEPARATOR) : []),
    [statusKey],
  );
  const [reloadCount, setReloadCount] = useState(0);
  const [loaded, setLoaded] = useState<LoadedState | null>(null);
  const generationRef = useRef(0);
  const loadingMoreRef = useRef<number | null>(null);

  // 조건(상태·유형·새로고침 횟수)이 바뀌면 키가 달라져 이전 결과는 자동으로 "불러오는 중"이 됨
  const key = `${statusKey}#${kind ?? ''}#${ownerId ?? ''}#${reloadCount}`;

  useEffect(() => {
    generationRef.current += 1;
    let cancelled = false;
    void (async () => {
      try {
        const result = await listFirstPages(targets, kind, ownerId);
        if (!cancelled) {
          setLoaded({
            key,
            phase: 'ready',
            pages: [result],
            pageIndex: 0,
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
      generationRef.current += 1;
    };
  }, [key, targets, kind, ownerId]);

  const current = loaded !== null && loaded.key === key ? loaded : null;

  let view: AdminJobListView = { phase: 'loading' };
  if (current?.phase === 'error') {
    view = { phase: 'error', error: current.error, canReset: current.canReset };
  } else if (current?.phase === 'ready') {
    const page = current.pages[current.pageIndex];
    view = {
      phase: 'ready',
      items: page.items,
      page: current.pageIndex + 1,
      hasMore: current.pageIndex < current.pages.length - 1 || page.next !== null,
      more: current.more,
    };
  }

  const reload = () => setReloadCount((count) => count + 1);

  const loadPrevious = () => {
    setLoaded((prev) =>
      prev?.key === key && prev.phase === 'ready' && prev.more !== 'loading'
        ? { ...prev, pageIndex: Math.max(0, prev.pageIndex - 1), more: 'idle' }
        : prev,
    );
  };

  const loadMore = async () => {
    if (current?.phase !== 'ready' || current.more === 'loading') return;
    if (current.pageIndex < current.pages.length - 1) {
      setLoaded({ ...current, pageIndex: current.pageIndex + 1, more: 'idle' });
      return;
    }
    const next = current.pages[current.pageIndex].next;
    if (!next) return;
    const generation = generationRef.current; // 누른 순간의 세대
    if (loadingMoreRef.current === generation) return;
    loadingMoreRef.current = generation;
    const setMore = (more: MoreState) =>
      setLoaded((prev) =>
        prev && prev.key === key && prev.phase === 'ready'
          ? { ...prev, more }
          : prev,
      );
    setMore('loading');
    try {
      const result = await listNextPages(kind, next, targets, ownerId);
      if (generationRef.current !== generation) return; // 그사이 조건이 바뀜 → 버림
      setLoaded((prev) =>
        prev && prev.key === key && prev.phase === 'ready'
          ? {
              ...prev,
              pages: [...prev.pages, result],
              pageIndex: prev.pageIndex + 1,
              more: 'idle',
            }
          : prev,
      );
    } catch {
      if (generationRef.current !== generation) return;
      setMore('error');
    } finally {
      if (loadingMoreRef.current === generation) loadingMoreRef.current = null;
    }
  };

  return { view, reload, loadMore, loadPrevious };
}
