import { useCallback, useRef, useState } from 'react';
import { errorMessage, useLoad } from '../../shared/hooks/useLoad';
import type { LoadState } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatActivity } from './supportApi';
import type { SupportRoom } from './supportApi';
import { getWorkEvents } from './workCardApi';
import type { WorkCardJob, WorkEvent } from './workCardApi';
import { workEventLabel, workStatusLabel } from './workCardFormat';
import './workCard.css';

export function WorkCardPanel({
  room,
  workRevision,
  jobState,
  reloadJob,
}: {
  room: SupportRoom;
  workRevision: number;
  jobState: LoadState<WorkCardJob | null>;
  reloadJob: () => void;
}) {
  const [activeTab, setActiveTab] = useState<'current' | 'history'>('current');
  const jobId = room.currentCard?.jobId ?? room.activeJobId ?? undefined;
  const version = JSON.stringify([room.id, workRevision, jobId]);

  return (
    <aside className="work-card-panel work-card-panel--operator">
      <div className="work-card-tabs" role="group" aria-label="업무 카드 보기">
        <button
          type="button"
          aria-pressed={activeTab === 'current'}
          onClick={() => setActiveTab('current')}
        >
          업무 카드
        </button>
        <button
          type="button"
          aria-pressed={activeTab === 'history'}
          onClick={() => setActiveTab('history')}
        >
          카드 이력
        </button>
      </div>
      <div className="support-work-card work-card-content">
        {activeTab === 'current' ? (
          <CurrentWorkStatus state={jobState} reload={reloadJob} />
        ) : (
          <WorkEventHistory
            key={`history:${version}`}
            roomId={room.id}
            operator
          />
        )}
      </div>
    </aside>
  );
}

function CurrentWorkStatus({
  state,
  reload,
}: {
  state: LoadState<WorkCardJob | null>;
  reload: () => void;
}) {
  // #169 등에서 제공하는 실제 업무 조작 컴포넌트가 연결될 자리.
  return (
    <section className="work-card-current" aria-label="현재 업무">
      <h3>현재 업무</h3>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' &&
        (state.data ? (
          <>
            <div className="work-card-current-info">
              <strong>
                {state.data.displayStatus || workStatusLabel(state.data.status)}
              </strong>
            </div>
            <WorkCardPreview job={state.data} />
          </>
        ) : (
          <p>표시할 현재 업무가 없습니다.</p>
        ))}
    </section>
  );
}

const operatorCards = [
  { label: '자료 제출 요청', action: 'REQUEST_SUBMISSION' },
  { label: '제출 자료 검토' },
  { label: '자료 보완 요청', action: 'REQUEST_REVISION' },
  { label: '견적 등록' },
  { label: '결제 확인' },
  { label: '생성·검수 관리' },
];

function WorkCardPreview({ job }: { job: WorkCardJob }) {
  // 조작 버튼은 분리된 제작·결제 UI에서 연결한다.
  return (
    <ul className="work-card-actions" aria-label="제작 업무 카드">
      {operatorCards.map((card) => {
        const available =
          card.action && job.allowedActions.includes(card.action);
        return (
          <li
            key={card.label}
            className={`work-card-preview${available ? ' work-card-preview--current' : ' work-card-preview--inactive'}`}
          >
            {card.label}
          </li>
        );
      })}
    </ul>
  );
}

function WorkEventItem({
  event,
  operator,
}: {
  event: WorkEvent;
  operator: boolean;
}) {
  const from = workStatusLabel(event.fromStatus);
  const to = workStatusLabel(event.toStatus);
  return (
    <li className="work-event-item">
      <strong>{workEventLabel(event.type)}</strong>
      <time dateTime={event.createdAt}>{formatActivity(event.createdAt)}</time>
      <small>제작 작업 #{event.jobId}</small>
      {(from || to) && (
        <p className="work-event-transition">
          {from && to && from !== to ? `${from} → ${to}` : (to ?? from)}
        </p>
      )}
      {operator && event.actorId && <small>처리 회원 #{event.actorId}</small>}
      {event.reason && (
        <p className="work-event-reason">사유: {event.reason}</p>
      )}
    </li>
  );
}

function WorkEventHistory({
  roomId,
  operator,
}: {
  roomId: string;
  operator: boolean;
}) {
  const load = useCallback(() => getWorkEvents(roomId), [roomId]);
  const { state, reload, update } = useLoad(
    load,
    '업무 이력을 불러오지 못했습니다.',
  );
  const [pending, setPending] = useState(false);
  const [moreError, setMoreError] = useState<string>();
  const inFlight = useRef(false);

  async function loadMore() {
    if (inFlight.current || state.status !== 'ready' || !state.data.nextCursor)
      return;
    const { items, nextCursor } = state.data;
    inFlight.current = true;
    setPending(true);
    setMoreError(undefined);
    try {
      const next = await getWorkEvents(roomId, nextCursor);
      if (next.nextCursor === nextCursor)
        throw new Error('Work event cursor did not advance');
      const known = new Set(items.map((event) => event.id));
      update({
        items: [
          ...items,
          ...next.items.filter((event) => !known.has(event.id)),
        ],
        nextCursor: next.nextCursor,
      });
    } catch (cause) {
      setMoreError(
        errorMessage(cause, '이전 업무 이력을 불러오지 못했습니다.'),
      );
    } finally {
      inFlight.current = false;
      setPending(false);
    }
  }

  return (
    <section className="work-card-history" aria-label="업무 카드 이력">
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          {state.data.items.length === 0 ? (
            <p>표시할 업무 이력이 없습니다.</p>
          ) : (
            <ol className="work-event-list">
              {state.data.items.map((event) => (
                <WorkEventItem
                  key={event.id}
                  event={event}
                  operator={operator}
                />
              ))}
            </ol>
          )}
          {moreError && (
            <p className="support-error" role="alert">
              {moreError}
            </p>
          )}
          {state.data.nextCursor && (
            <SubmitButton
              type="button"
              className="button work-history-more"
              pending={pending}
              pendingText="불러오는 중…"
              onClick={() => void loadMore()}
            >
              {moreError ? '다시 시도' : '이전 이력 더 보기'}
            </SubmitButton>
          )}
        </>
      )}
    </section>
  );
}
