// 화면이 열릴 때 데이터를 한 번 불러오는 공통 훅 (로딩 → 성공/실패, 다시 시도)
// load는 useCallback으로 감싸서 넘김 (값이 바뀌면 다시 불러옴). 늦게 온 옛 응답은 버림
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../api/ApiError';

export type LoadState<T> =
  | { status: 'loading' }
  | { status: 'error'; message: string; httpStatus: number }
  | { status: 'ready'; data: T };

export function errorMessage(error: unknown, fallback: string): string {
  return error instanceof ApiError ? error.message : fallback;
}

export function useLoad<T>(load: () => Promise<T>, fallbackMessage: string) {
  const [state, setState] = useState<LoadState<T>>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  // 조용한 새로고침(refresh) 중에는 실패해도 화면에 이미 있는 값을 지우지 않음
  const silentRef = useRef(false);

  useEffect(() => {
    let cancelled = false;
    const silent = silentRef.current;
    silentRef.current = false;
    load().then(
      (data) => {
        if (!cancelled) setState({ status: 'ready', data });
      },
      (error: unknown) => {
        if (cancelled || silent) return;
        setState({
          status: 'error',
          message: errorMessage(error, fallbackMessage),
          httpStatus: error instanceof ApiError ? error.status : 0,
        });
      },
    );
    return () => {
      cancelled = true;
    };
  }, [load, fallbackMessage, reloadKey]);

  // 화면에 "불러오는 중"을 보여 주며 다시 불러옴
  const reload = () => {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  };
  // "불러오는 중" 표시 없이 다시 불러옴 (진행 상황을 주기적으로 갱신할 때)
  const refresh = useCallback(() => {
    silentRef.current = true;
    setReloadKey((key) => key + 1);
  }, []);
  // 이미 가진 값을 바꿀 때 (켜기/끄기 응답 등). 로딩 표시 없음
  const update = (data: T) => setState({ status: 'ready', data });

  return { state, reload, refresh, update };
}
