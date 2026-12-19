import { useCallback, useRef, useState } from 'react';
import { errorMessage, useLoad } from '../../shared/hooks/useLoad';
import type { LoadState } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatActivity } from './supportApi';
import type { SupportRoom } from './supportApi';
import { getWorkEvents } from './workCardApi';
import type { WorkCardJob, WorkEvent, WorkMessageDetails } from './workCardApi';
import { workEventLabel, workStatusLabel } from './workCardFormat';
import './workCard.css';

export function WorkCardPanel({
  room,
  workRevision,
  jobState,
  reloadJob,
  customer,
  details,
}: {
  room: SupportRoom;
  workRevision: number;
  jobState: LoadState<WorkCardJob | null>;
  reloadJob: () => void;
  customer?: { id?: string; name: string };
  details: WorkMessageDetails;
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
            assignedAdmin={room.assignedAdmin}
            customer={customer}
            details={details}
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
  { label: '견적 등록', action: 'REGISTER_QUOTE' },
  { label: '결제 확인' },
  { label: '생성·검수 관리' },
];

function WorkCardPreview({ job }: { job: WorkCardJob }) {
  // 조작 버튼은 분리된 제작·결제 UI에서 연결한다.
  return (
    <ul className="work-card-actions" aria-label="제작 업무 카드">
      {operatorCards.map((card) => {
        const available = card.action
          ? job.allowedActions.includes(card.action)
          : card.label === '제출 자료 검토'
            ? Boolean(
                job.latestSubmission &&
                ['REVIEWING', 'PAID_REVISION_REVIEW'].includes(job.status),
              )
            : card.label === '결제 확인'
              ? Boolean(job.pendingOrder || job.paymentSummary)
              : [
                  'PAID',
                  'GENERATING',
                  'TESTING',
                  'GENERATION_FAILED',
                  'TEST_FAILED',
                  'INSPECTION',
                ].includes(job.status);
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
  assignedAdmin,
  customer,
  details,
}: {
  event: WorkEvent;
  assignedAdmin: SupportRoom['assignedAdmin'];
  customer?: { id?: string; name: string };
  details: WorkMessageDetails;
}) {
  const system = ['QUOTE_EXPIRED', 'PAYMENT_CONFIRMED'].includes(event.type);
  const actorRole = [
    'SUBMISSION_REQUESTED',
    'REVISION_REQUESTED',
    'QUOTE_REGISTERED',
  ].includes(event.type)
    ? '운영자'
    : ['SUBMISSION_RECEIVED', 'JOB_CANCELED', 'QUOTE_AGREED'].includes(
          event.type,
        )
      ? '고객'
      : '회원';
  const actorName =
    event.actorId && assignedAdmin?.id === event.actorId
      ? assignedAdmin.name
      : event.actorId && customer?.id === event.actorId
        ? customer.name
        : actorRole;
  const quote =
    event.quoteId && details.quotes[event.quoteId]?.jobId === event.jobId
      ? details.quotes[event.quoteId]
      : undefined;
  const payment = event.paymentId
    ? details.payments[event.paymentId]
    : undefined;
  const submission =
    event.submissionId &&
    details.submissions[event.submissionId]?.jobId === event.jobId
      ? details.submissions[event.submissionId]
      : undefined;
  const amount =
    event.type === 'PAYMENT_CONFIRMED'
      ? payment
      : ['QUOTE_REGISTERED', 'QUOTE_AGREED', 'QUOTE_EXPIRED'].includes(
            event.type,
          )
        ? quote
        : undefined;
  const amountLabel =
    event.type === 'PAYMENT_CONFIRMED'
      ? '결제 금액'
      : event.type === 'QUOTE_AGREED'
        ? '동의 금액'
        : event.type === 'QUOTE_EXPIRED'
          ? '만료 견적 금액'
          : '견적 금액';
  const reason =
    event.type === 'QUOTE_REGISTERED'
      ? (quote?.reason ?? event.reason)
      : event.reason;
  return (
    <li className="work-event-item">
      <div className="work-event-heading">
        <strong>{workEventLabel(event.type)}</strong>
        <time dateTime={event.createdAt}>
          {formatActivity(event.createdAt)}
        </time>
      </div>
      <dl className="work-event-fields">
        {actorRole !== '고객' && (
          <>
            <dt>처리자</dt>
            <dd>
              {event.actorId
                ? `${actorName} #${event.actorId}`
                : system
                  ? '시스템'
                  : '정보 없음'}
            </dd>
          </>
        )}
        {event.type === 'SUBMISSION_REQUESTED' && (
          <>
            <dt>요청 대상</dt>
            <dd>
              {customer?.name ?? '고객'}
              {customer?.id && ` #${customer.id}`}
            </dd>
          </>
        )}
        {event.type === 'SUBMISSION_RECEIVED' && submission && (
          <>
            <dt>제출 버전</dt>
            <dd>{submission.version}차</dd>
            <dt>PDF 파일명</dt>
            <dd>{submission.fileName}</dd>
          </>
        )}
        {event.type === 'SUBMISSION_RECEIVED' &&
          !submission &&
          event.submissionId && (
            <>
              <dt>제출 자료</dt>
              <dd>#{event.submissionId}</dd>
            </>
          )}
        {event.quoteId && !quote && (
          <>
            <dt>견적 번호</dt>
            <dd>#{event.quoteId}</dd>
          </>
        )}
        {event.type === 'PAYMENT_CONFIRMED' && event.paymentId && (
          <>
            <dt>결제 번호</dt>
            <dd>#{event.paymentId}</dd>
          </>
        )}
        {amount && (
          <>
            <dt>{amountLabel}</dt>
            <dd>
              {amount.amount.toLocaleString('ko-KR')}
              {amount.currency === 'KRW' ? '원' : ` ${amount.currency}`}
            </dd>
          </>
        )}
        {reason && (
          <>
            <dt>
              {event.type === 'QUOTE_REGISTERED'
                ? '산정 사유'
                : event.type === 'REVISION_REQUESTED'
                  ? '보완 사유'
                  : event.type === 'JOB_CANCELED'
                    ? '취소 사유'
                    : '처리 사유'}
            </dt>
            <dd className="work-event-reason">{reason}</dd>
          </>
        )}
        {event.type === 'QUOTE_REGISTERED' && quote && (
          <>
            <dt>유효기간</dt>
            <dd>{formatActivity(quote.expiresAt)}</dd>
          </>
        )}
      </dl>
    </li>
  );
}

function WorkEventHistory({
  roomId,
  assignedAdmin,
  customer,
  details,
}: {
  roomId: string;
  assignedAdmin: SupportRoom['assignedAdmin'];
  customer?: { id?: string; name: string };
  details: WorkMessageDetails;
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
                  assignedAdmin={assignedAdmin}
                  customer={customer}
                  details={details}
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
