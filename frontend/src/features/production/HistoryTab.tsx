// O03 이력 탭: 상담방 업무 이벤트(API-08-04) 중 이 작업의 것만 표시, 커서 "더 보기"
import { useCallback } from 'react';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { getWorkEvents } from '../support/workCardApi';
import { workEventLabel, workStatusLabel } from '../support/workCardFormat';
import type { AdminJobDetail } from './jobDetailApi';
import { formatDateTime } from './jobDetailFormat';
import { useCursorFeed } from './useCursorFeed';

const LOAD_FAILED = '업무 이력을 불러오지 못했습니다.';

export function HistoryTab({ job }: { job: AdminJobDetail }) {
  const { id: jobId, roomId } = job;
  const fetchPage = useCallback(
    (cursor?: string) => getWorkEvents(roomId, cursor),
    [roomId],
  );
  const { state, more, reload, loadMore } = useCursorFeed(
    fetchPage,
    LOAD_FAILED,
  );

  const events =
    state.status === 'ready'
      ? state.items.filter((event) => event.jobId === jobId)
      : [];

  return (
    <div>
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && events.length === 0 && (
        <EmptyView message="표시할 업무 이력이 없습니다." />
      )}
      {events.length > 0 && (
        <ol className="o03-events">
          {events.map((event) => {
            const from = workStatusLabel(event.fromStatus);
            const to = workStatusLabel(event.toStatus);
            const customerAction = [
              'SUBMISSION_RECEIVED',
              'JOB_CANCELED',
              'QUOTE_AGREED',
            ].includes(event.type);
            return (
              <li key={event.id} className="o03-event">
                <p className="o03-event-title">
                  <strong>{workEventLabel(event.type)}</strong>{' '}
                  <span className="o03-muted">
                    {formatDateTime(event.createdAt)}
                  </span>
                </p>
                {from !== to && (
                  <p className="o03-muted">
                    {from ?? '-'} → {to ?? '-'}
                  </p>
                )}
                {event.actorId && !customerAction && (
                  <p>처리 운영자 #{event.actorId}</p>
                )}
                {event.reason && <p>사유: {event.reason}</p>}
                {(event.submissionId || event.quoteId || event.paymentId) && (
                  <p className="o03-muted">
                    {event.submissionId && `제출본 #${event.submissionId} `}
                    {event.quoteId && `견적 #${event.quoteId} `}
                    {event.paymentId && `결제 #${event.paymentId}`}
                  </p>
                )}
              </li>
            );
          })}
        </ol>
      )}

      {state.status === 'ready' && more.error && (
        <p className="o03-error" role="alert">
          {more.error}
        </p>
      )}
      {state.status === 'ready' && state.nextCursor && (
        <p>
          <SubmitButton
            type="button"
            className="button"
            pending={more.pending}
            pendingText="불러오는 중…"
            onClick={() => void loadMore()}
          >
            {more.error ? '다시 시도' : '더 보기'}
          </SubmitButton>
        </p>
      )}
    </div>
  );
}
