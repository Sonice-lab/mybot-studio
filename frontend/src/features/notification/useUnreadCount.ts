// 미확인 알림 수 30초 폴링 (F-NOT-002, AC-57a)
// - unread-count만 호출하고 확인 처리(acknowledge)는 절대 하지 않음
// - 탭이 숨겨져 있으면 건너뛰고, 다시 보이면 바로 1번 조회
// - 401·403(로그아웃·이용 불가)이면 폴링 중지. 화면 이동은 apiClient·RouteGuard 규칙을 따름
// - 컴포넌트가 사라지면(로그아웃 후 헤더 제거 등) 타이머 정리
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { notificationApi } from './notificationApi';

export const UNREAD_POLL_INTERVAL_MS = 30_000;

export interface UnreadCountState {
  count: number | null; // 첫 응답 전에는 null
  refresh: () => void; // 확인 처리 직후 등 바로 다시 조회
}

export function useUnreadCount(): UnreadCountState {
  const [count, setCount] = useState<number | null>(null);
  const stoppedRef = useRef(false);

  const refresh = useCallback(() => {
    if (stoppedRef.current) return;
    notificationApi
      .getUnreadCount()
      .then((view) => setCount(view.count))
      .catch((error: unknown) => {
        if (
          error instanceof ApiError &&
          (error.status === 401 || error.status === 403)
        ) {
          stoppedRef.current = true;
        }
        // 네트워크 오류 등은 다음 주기에 다시 시도 (숫자는 그대로 둠)
      });
  }, []);

  useEffect(() => {
    stoppedRef.current = false;
    refresh();

    const timer = window.setInterval(() => {
      if (stoppedRef.current) {
        window.clearInterval(timer);
        return;
      }
      if (!document.hidden) refresh();
    }, UNREAD_POLL_INTERVAL_MS);

    const handleVisibility = () => {
      if (!document.hidden) refresh();
    };
    document.addEventListener('visibilitychange', handleVisibility);

    return () => {
      stoppedRef.current = true;
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', handleVisibility);
    };
  }, [refresh]);

  return { count, refresh };
}
