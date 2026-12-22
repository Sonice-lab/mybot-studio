// 알림 목록 드롭다운 내용 (N01). 열릴 때 목록을 불러오고, 화면에 보인 미확인 알림만 확인 처리
// 알림을 누르면 해당 화면으로 이동 (#84). 이동할 곳을 모르는 알림은 누를 수 없음
// 1차 범위 밖(P1): 개별·전체 읽음 버튼, 전체 알림 페이지
import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { ApiError } from '../../shared/api/ApiError';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { notificationApi } from './notificationApi';
import {
  formatNotificationTime,
  notificationTitle,
} from './notificationFormat';
import { submissionApi } from '../production/submissionApi';
import {
  consultationRoomPath,
  notificationPath,
  roomLookupJobId,
} from './notificationRoute';
import type { NotificationView } from './types';
import {
  UNREAD_ID_ATTRIBUTE,
  useAcknowledgeVisible,
} from './useAcknowledgeVisible';

const PAGE_SIZE = 20;

type PanelState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | {
      status: 'ready';
      items: NotificationView[];
      nextCursor: string | null;
      loadingMore: boolean;
      moreError: boolean;
    };

function errorMessage(error: unknown): string {
  return error instanceof ApiError
    ? error.message
    : '알림을 불러오지 못했습니다.';
}

// 첫 페이지 조회 결과를 "계산만" 함 (effect 안에서 setState를 바로 부르지 않기 위해 분리)
async function fetchFirstPage(): Promise<PanelState> {
  try {
    const page = await notificationApi.getList(null, PAGE_SIZE);
    return {
      status: 'ready',
      items: page.items,
      nextCursor: page.nextCursor,
      loadingMore: false,
      moreError: false,
    };
  } catch (error) {
    return { status: 'error', message: errorMessage(error) };
  }
}

interface NotificationPanelProps {
  id: string;
  onAcknowledged: () => void; // 확인 처리 성공 → 배지 숫자 다시 조회
  onNavigate: () => void; // 알림을 눌러 화면을 옮길 때 → 목록 닫기
}

export function NotificationPanel({
  id,
  onAcknowledged,
  onNavigate,
}: NotificationPanelProps) {
  const navigate = useNavigate();
  const { me } = useAuth();
  const [state, setState] = useState<PanelState>({ status: 'loading' });
  const listRef = useRef<HTMLUListElement>(null);
  const items = state.status === 'ready' ? state.items : null;

  useAcknowledgeVisible(listRef, items, onAcknowledged);

  // 알림을 누르면 이동. 자료 제출·보완 요청 알림은 작업의 상담방으로 (조회에 실패하면 기본 화면으로)
  const open = useCallback(
    async (item: NotificationView, fallback: string) => {
      let destination = fallback;
      const jobId = me ? roomLookupJobId(me.role, item) : null;
      if (jobId) {
        try {
          const job = await submissionApi.getJob(jobId);
          destination = consultationRoomPath(job.roomId);
        } catch {
          // 상담방 번호를 얻지 못하면 기본 화면(자료 제출)으로 이동
        }
      }
      onNavigate();
      void navigate(destination);
    },
    [me, navigate, onNavigate],
  );

  useEffect(() => {
    let ignore = false; // 닫힌 뒤 늦게 온 응답은 무시
    void fetchFirstPage().then((next) => {
      if (!ignore) setState(next);
    });
    return () => {
      ignore = true;
    };
  }, []);

  const retry = useCallback(() => {
    setState({ status: 'loading' });
    void fetchFirstPage().then(setState);
  }, []);

  const loadMore = useCallback(async () => {
    if (state.status !== 'ready' || !state.nextCursor || state.loadingMore) {
      return;
    }
    const cursor = state.nextCursor;
    setState({ ...state, loadingMore: true, moreError: false });
    try {
      const page = await notificationApi.getList(cursor, PAGE_SIZE);
      setState((prev) =>
        prev.status === 'ready'
          ? {
              ...prev,
              items: [...prev.items, ...page.items],
              nextCursor: page.nextCursor,
              loadingMore: false,
            }
          : prev,
      );
    } catch {
      setState((prev) =>
        prev.status === 'ready'
          ? { ...prev, loadingMore: false, moreError: true }
          : prev,
      );
    }
  }, [state]);

  return (
    <div
      id={id}
      className="notification-panel"
      role="dialog"
      aria-label="알림 목록"
    >
      <p className="notification-panel__title">알림</p>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
      )}
      {state.status === 'ready' && state.items.length === 0 && (
        <EmptyView message="새 알림이 없습니다." />
      )}
      {state.status === 'ready' && state.items.length > 0 && (
        <>
          <ul
            ref={listRef}
            className="notification-panel__list"
            aria-label="최근 알림"
            tabIndex={0}
          >
            {state.items.map((item) => {
              const unread = item.readAt === null;
              const target = me ? notificationPath(me.role, item) : null;
              const content = (
                <>
                  <div className="notification-item__head">
                    <span className="notification-item__title">
                      {notificationTitle(item.type)}
                    </span>
                    {unread && (
                      <span className="notification-item__new">새 알림</span>
                    )}
                  </div>
                  <p className="notification-item__message">{item.message}</p>
                  <time
                    className="notification-item__time"
                    dateTime={item.createdAt}
                  >
                    {formatNotificationTime(item.createdAt)}
                  </time>
                </>
              );
              return (
                <li
                  key={item.id}
                  className={
                    unread
                      ? 'notification-item notification-item--unread'
                      : 'notification-item'
                  }
                  {...(unread ? { [UNREAD_ID_ATTRIBUTE]: item.id } : {})}
                >
                  {target ? (
                    <button
                      type="button"
                      className="notification-item__link"
                      onClick={() => void open(item, target)}
                    >
                      {content}
                    </button>
                  ) : (
                    content
                  )}
                </li>
              );
            })}
          </ul>
          {state.nextCursor && (
            <div className="notification-panel__more">
              {state.moreError && (
                <p role="alert">알림을 더 불러오지 못했습니다.</p>
              )}
              <button
                type="button"
                className="button"
                onClick={() => void loadMore()}
                disabled={state.loadingMore}
              >
                {state.loadingMore ? '불러오는 중…' : '더 보기'}
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}
