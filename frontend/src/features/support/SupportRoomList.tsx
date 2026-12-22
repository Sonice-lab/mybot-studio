import { useEffect, useState } from 'react';
import { generatePath, Link, useLocation, useSearchParams } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { ConsultationStartButton } from './ConsultationStartButton';
import { formatActivity, listRooms, roomError } from './supportApi';
import type { RoomPage } from './supportApi';
import './support.css';

const savedInquiryPages = new Map<string, RoomPage>();
const pageCacheLimit = 30;

export function SupportRoomList({ operator = false }: { operator?: boolean }) {
  const { me } = useAuth();
  const { search } = useLocation();
  const [version, setVersion] = useState(0);
  return (
    <RoomList
      key={JSON.stringify([me?.id, search, version])}
      operator={operator}
      operatorId={operator ? me?.id : undefined}
      cacheKey={JSON.stringify([me?.id, search])}
      refresh={() => setVersion((value) => value + 1)}
    />
  );
}

function RoomList({
  operator,
  operatorId,
  cacheKey,
  refresh,
}: {
  operator: boolean;
  operatorId?: string;
  cacheKey: string;
  refresh: () => void;
}) {
  const [params, setParams] = useSearchParams();
  const productionTab = operator || params.get('type') === 'PRODUCTION';
  const selectedTab = productionTab
    ? 'production-inquiry-tab'
    : 'all-inquiry-tab';
  const statusValue = params.get('status');
  const status =
    operator && (statusValue === 'OPEN' || statusValue === 'CLOSED')
      ? statusValue
      : undefined;
  const unassigned = operator && params.get('unassigned') === 'true';
  const cursors = params.getAll('cursor').filter(Boolean);
  const cursor = cursors.at(-1);
  const [page, setPage] = useState(() =>
    operator ? savedInquiryPages.get(cacheKey) : undefined,
  );
  const [preservePage] = useState(() =>
    Boolean(cursor && operator && savedInquiryPages.has(cacheKey)),
  );
  const [error, setError] = useState<string>();
  const showRefreshAction = Boolean(operator && cursor);
  const title = operator ? '문의' : '문의 내역';
  const listPath = operator ? paths.O13 : paths.C03;
  const detailPath = operator ? paths.O04 : paths.C04;

  useEffect(() => {
    let disposed = false;
    let loading = false;

    async function load() {
      if (loading) return;
      loading = true;
      try {
        const result = await listRooms({
          cursor,
          status,
          unassigned,
          operatorId,
          limit: operator ? 5 : undefined,
        });
        if (disposed) return;
        if (operator) {
          savedInquiryPages.delete(cacheKey);
          savedInquiryPages.set(cacheKey, result);
          if (savedInquiryPages.size > pageCacheLimit) {
            const oldestKey = savedInquiryPages.keys().next().value;
            if (oldestKey !== undefined) savedInquiryPages.delete(oldestKey);
          }
        }
        setPage(result);
        setError(undefined);
      } catch (cause) {
        if (!disposed) {
          if (operator) savedInquiryPages.delete(cacheKey);
          setPage(undefined);
          setError(roomError(cause));
        }
      } finally {
        loading = false;
      }
    }

    if (!preservePage) void load();
    if (!operator)
      return () => {
        disposed = true;
      };
    if (cursor)
      return () => {
        disposed = true;
      };
    const poll = window.setInterval(() => {
      void load();
    }, 30_000);
    return () => {
      disposed = true;
      window.clearInterval(poll);
    };
  }, [cacheKey, cursor, operator, operatorId, preservePage, status, unassigned]);

  function firstPage(filter?: { name: string; value: string }) {
    const next = new URLSearchParams(params);
    next.delete('cursor');
    if (filter?.value) next.set(filter.name, filter.value);
    else if (filter) next.delete(filter.name);
    if (next.toString() === params.toString()) refresh();
    else setParams(next);
  }

  function goToPage(stack: string[]) {
    const next = new URLSearchParams(params);
    next.delete('cursor');
    stack.forEach((value) => next.append('cursor', value));
    setParams(next);
  }

  return (
    <section className="support-page support-viewport support-list-page">
      <div className="support-list-heading">
        <h1>{title}</h1>
        {operator && (
          <div
            className="support-toolbar support-list-refresh"
            data-visible={showRefreshAction}
            aria-hidden={!showRefreshAction}
          >
            <span role="status">
              최신 문의는 첫 페이지에서 확인할 수 있습니다.
            </span>
            <button
              type="button"
              className="button"
              disabled={!showRefreshAction}
              onClick={() => firstPage()}
            >
              첫 페이지로 이동
            </button>
          </div>
        )}
      </div>
      <div className="support-list-controls">
        <div
          className="support-inquiry-tabs"
          role="tablist"
          aria-label="문의 유형"
        >
          {!operator && (
            <button
              type="button"
              role="tab"
              id="all-inquiry-tab"
              aria-selected={!productionTab}
              aria-controls="production-inquiry-panel"
              onClick={() => {
                if (productionTab) firstPage({ name: 'type', value: '' });
              }}
            >
              전체
            </button>
          )}
          <button
            type="button"
            role="tab"
            id="production-inquiry-tab"
            aria-selected={productionTab}
            aria-controls="production-inquiry-panel"
            onClick={() => {
              if (!productionTab)
                firstPage({ name: 'type', value: 'PRODUCTION' });
            }}
          >
            제작 문의
          </button>
          <button type="button" role="tab" aria-selected="false" disabled>
            일반 문의 <small>(예정)</small>
          </button>
        </div>
        {!operator && <ConsultationStartButton search={params.toString()} />}
        {operator && (
          <div className="support-toolbar support-filters">
            <label>
              <input
                type="checkbox"
                checked={unassigned}
                onChange={(event) =>
                  firstPage({
                    name: 'unassigned',
                    value: event.target.checked ? 'true' : '',
                  })
                }
              />
              미배정만 보기
            </label>
            <label>
              <select
                aria-label="문의 상태"
                value={status ?? ''}
                onChange={(event) =>
                  firstPage({ name: 'status', value: event.target.value })
                }
              >
                <option value="">전체</option>
                <option value="OPEN">진행 중</option>
                <option value="CLOSED">종료</option>
              </select>
            </label>
          </div>
        )}
      </div>
      <div
        className="support-room-results"
        id="production-inquiry-panel"
        role="tabpanel"
        aria-labelledby={selectedTab}
      >
        {error && <ErrorView message={error} onRetry={refresh} />}
        {!page && !error && <LoadingView />}
        {!error && page && (
          <>
            {page.items.length === 0 ? (
              <p className="support-room-empty">
                {operator
                  ? '표시할 제작 문의가 없습니다.'
                  : '진행 중인 문의가 없습니다.'}
              </p>
            ) : (
              <ul
                className={
                  operator
                    ? 'support-rooms support-rooms--paged'
                    : 'support-rooms'
                }
              >
                {page.items.map((room) => (
                  <li key={room.id}>
                    <Link
                      to={generatePath(detailPath, { roomId: room.id })}
                      state={{
                        returnTo: {
                          pathname: listPath,
                          search: params.toString(),
                        },
                      }}
                    >
                      <div className="support-room-heading">
                        <strong>제작 문의 #{room.id}</strong>
                        <span
                          className={`support-room-badge support-room-badge--${room.status.toLowerCase()}`}
                        >
                          {room.status === 'OPEN' ? '진행 중' : '종료'}
                        </span>
                        {operator && (
                          <span className="support-room-assignee">
                            담당자{' '}
                            {room.assignedAdmin ? (
                              <strong>{room.assignedAdmin.name}</strong>
                            ) : (
                              '미배정'
                            )}
                          </span>
                        )}
                      </div>
                      <div className="support-room-summary">
                        <p>
                          {room.previewText ??
                            room.lastMessage?.text ??
                            '아직 메시지가 없습니다.'}
                        </p>
                        <time dateTime={room.lastActivityAt}>
                          {formatActivity(room.lastActivityAt)}
                        </time>
                      </div>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </>
        )}
      </div>
      {!error &&
        page &&
        (cursors.length > 0 || (page.hasMore && page.nextCursor)) && (
          <nav
            className="support-toolbar support-pagination"
            aria-label="문의 목록 페이지"
          >
            <button
              type="button"
              className="button"
              disabled={!cursor}
              onClick={() => goToPage(cursors.slice(0, -1))}
            >
              이전
            </button>
            <span>{cursors.length + 1} 페이지</span>
            <button
              type="button"
              className="button"
              disabled={!page.hasMore || !page.nextCursor}
              onClick={() => {
                if (page.nextCursor) goToPage([...cursors, page.nextCursor]);
              }}
            >
              다음
            </button>
          </nav>
        )}
    </section>
  );
}
