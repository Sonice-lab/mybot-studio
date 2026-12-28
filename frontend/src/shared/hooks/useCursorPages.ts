import { useEffect, useRef, useState } from 'react';

interface Batch<T> {
  items: T[];
  nextCursor: string | null;
}

type State<T, E> =
  | { status: 'loading' }
  | { status: 'error'; error: E }
  | { status: 'ready'; items: T[]; nextCursor: string | null; page: number };

// 서버가 반환한 묶음과 화면의 페이지 크기가 다르면 남은 항목을 다음 페이지에 이어 붙인다.
export function useCursorPages<T extends { id: string }, E>(
  load: (cursor?: string) => Promise<Batch<T>>,
  pageSize: number,
  formatError: (cause: unknown) => E,
) {
  const [state, setState] = useState<State<T, E>>({ status: 'loading' });
  const [more, setMore] = useState<'idle' | 'loading' | 'error'>('idle');
  const [revision, setRevision] = useState(0);
  const generation = useRef(0);

  useEffect(() => {
    const request = ++generation.current;
    void load().then(
      (batch) => {
        if (request === generation.current) setState({ status: 'ready', ...batch, page: 1 });
      },
      (cause) => {
        if (request === generation.current) setState({ status: 'error', error: formatError(cause) });
      },
    );
    return () => {
      generation.current += 1;
    };
  }, [load, revision, formatError]);

  const reload = () => {
    generation.current += 1;
    setMore('idle');
    setState({ status: 'loading' });
    setRevision((value) => value + 1);
  };

  if (state.status !== 'ready') return { state, reload, more, pagination: null };

  const { items, nextCursor } = state;
  const knownPages = Math.ceil(items.length / pageSize);
  const page = Math.min(state.page, Math.max(1, knownPages));
  const totalPages = Math.max(1, knownPages + (nextCursor ? 1 : 0));
  const onChange = async (target: number) => {
    if (more === 'loading' || target === page || target < 1 || target > totalPages) return;
    if (target <= knownPages && (!nextCursor || target * pageSize <= items.length)) {
      setState({ ...state, page: target });
      setMore('idle');
      return;
    }
    if (!nextCursor) return;
    const request = generation.current;
    setMore('loading');
    try {
      const merged = new Map(items.map((item) => [item.id, item]));
      let cursor: string | null = nextCursor;
      const seen = new Set<string>();
      while (cursor && merged.size < target * pageSize) {
        if (seen.has(cursor)) throw new Error('Repeated cursor');
        seen.add(cursor);
        const batch = await load(cursor);
        if (request !== generation.current) return;
        for (const item of batch.items) merged.set(item.id, item);
        cursor = batch.nextCursor;
      }
      setState({
        status: 'ready',
        items: [...merged.values()],
        nextCursor: cursor,
        page: Math.min(target, Math.max(1, Math.ceil(merged.size / pageSize))),
      });
      setMore('idle');
    } catch {
      if (request === generation.current) setMore('error');
    }
  };

  return {
    state: { ...state, items: items.slice((page - 1) * pageSize, page * pageSize) },
    reload,
    more,
    pagination: { page, totalPages, onChange, pending: more === 'loading' },
  };
}
