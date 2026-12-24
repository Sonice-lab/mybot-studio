import { useCallback, useRef, useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { jobDetailApi } from '../production/jobDetailApi';
import { ApiError } from '../../shared/api/ApiError';
import { errorMessage, useLoad } from '../../shared/hooks/useLoad';
import type { LoadState } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatActivity } from './supportApi';
import type { SupportRoom } from './supportApi';
import { getWorkEvents } from './workCardApi';
import type { WorkCardJob, WorkEvent, WorkMessageDetails } from './workCardApi';
import { hasUnconfirmedPayment, workEventLabel, workStatusLabel } from './workCardFormat';
import './workCard.css';

export function WorkCardPanel({
  room,
  workRevision,
  jobState,
  onChanged,
  canOperate,
  customer,
  details,
}: {
  room: SupportRoom;
  workRevision: number;
  jobState: LoadState<WorkCardJob | null>;
  onChanged: () => void;
  canOperate: boolean;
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
          <CurrentWorkStatus
            state={jobState}
            onChanged={onChanged}
            canOperate={canOperate}
          />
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
  onChanged,
  canOperate,
}: {
  state: LoadState<WorkCardJob | null>;
  onChanged: () => void;
  canOperate: boolean;
}) {
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const inFlight = useRef(false);

  async function requestSubmission(jobId: string) {
    if (inFlight.current) return;
    inFlight.current = true;
    setPending(true);
    setError(null);
    try {
      await jobDetailApi.requestSubmission(jobId);
      onChanged();
    } catch (cause) {
      if (cause instanceof ApiError && cause.code === 'ROOM_ASSIGNED_TO_OTHER') {
        setError('다른 운영자가 담당 중인 작업입니다. 최신 상태를 확인해 주세요.');
        onChanged();
      } else if (cause instanceof ApiError && cause.code === 'INVALID_STATE') {
        setError('현재 작업 상태가 바뀌어 자료 제출을 요청할 수 없습니다.');
        onChanged();
      } else {
        setError(errorMessage(cause, '자료 제출 요청에 실패했습니다. 다시 시도해 주세요.'));
        if (cause instanceof ApiError && cause.status === 409) onChanged();
      }
    } finally {
      inFlight.current = false;
      setPending(false);
    }
  }
  return (
    <section className="work-card-current" aria-label="현재 업무">
      <h3>현재 업무</h3>
      {error && <p className="support-error" role="alert">{error}</p>}
      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <p role="alert">
          {state.httpStatus === 0 ? '서버에 연결할 수 없습니다.' : state.message}
        </p>
      )}
      {state.status === 'ready' &&
        (state.data ? (
          <>
            <div className="work-card-current-info">
              <strong>
                {hasUnconfirmedPayment(state.data)
                  ? '결제 확인 중'
                  : state.data.displayStatus || workStatusLabel(state.data.status)}
              </strong>
            </div>
            <WorkCardPreview
              job={state.data}
              canOperate={canOperate}
              pending={pending}
              onRequestSubmission={requestSubmission}
            />
          </>
        ) : (
          <p>표시할 현재 업무가 없습니다.</p>
        ))}
    </section>
  );
}

const operatorCards = [
  { label: '자료 제출 요청', action: 'REQUEST_SUBMISSION' },
  { label: '제출 자료 검토', path: paths.O05 },
  { label: '자료 보완 요청', action: 'REQUEST_REVISION', path: paths.O05, search: '?tab=decision' },
  { label: '견적 등록', action: 'REGISTER_QUOTE', path: paths.O06 },
  { label: '결제 확인', path: paths.O10_DETAIL },
  { label: '생성·검수 관리', path: paths.O07 },
];

function WorkCardPreview({
  job,
  canOperate,
  pending,
  onRequestSubmission,
}: {
  job: WorkCardJob;
  canOperate: boolean;
  pending: boolean;
  onRequestSubmission: (jobId: string) => Promise<void>;
}) {
  const orderId = job.pendingOrder?.id ?? job.paymentSummary?.orderId;
  return (
    <ul className="work-card-actions" aria-label="제작 업무 카드">
      {operatorCards.map((card) => {
        const available = canOperate && (card.action
          ? job.allowedActions.includes(card.action)
          : card.label === '제출 자료 검토'
            ? Boolean(
                job.latestSubmission &&
                ['REVIEWING', 'PAID_REVISION_REVIEW'].includes(job.status),
              )
            : card.label === '결제 확인'
              ? Boolean(orderId)
              : [
                  'PAID',
                  'GENERATING',
                  'TESTING',
                  'GENERATION_FAILED',
                  'TEST_FAILED',
                  'INSPECTION',
                ].includes(job.status));
        const className = `work-card-preview${available && !pending ? ' work-card-preview--current' : ' work-card-preview--inactive'}`;
        return (
          <li key={card.label} className="work-card-action-item">
            {card.path && available && !pending ? (
              <Link
                className={className}
                to={{
                  pathname: card.path === paths.O10_DETAIL && orderId
                    ? generatePath(paths.O10_DETAIL, { orderId })
                    : generatePath(card.path, { jobId: job.id }),
                  search: card.path === paths.O10_DETAIL
                    ? new URLSearchParams({ jobId: job.id }).toString()
                    : card.search ?? '',
                }}
              >
                {card.label}
              </Link>
            ) : card.action === 'REQUEST_SUBMISSION' ? (
              <button
                type="button"
                className={className}
                disabled={!available || pending}
                onClick={() => void onRequestSubmission(job.id)}
              >
                {pending ? '요청 중…' : card.label}
              </button>
            ) : (
              <span className={className}>{card.label}</span>
            )}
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
            <dd>v{submission.version}</dd>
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
