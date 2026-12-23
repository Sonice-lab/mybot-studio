import { useRef, useState, type FormEvent } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { jobDetailApi } from '../production/jobDetailApi';
import { agreeQuote } from '../production/productionPaymentApi';
import { STATE_CHANGED_MESSAGE, toPaymentActionError } from '../production/productionPaymentFormat';
import { formatAmount, quoteStatusLabel } from '../production/jobDetailFormat';
import { ReviewConfirmDialog } from '../production/ReviewConfirmDialog';
import '../production/submissionReview.css';
import { ApiError } from '../../shared/api/ApiError';
import { errorMessage } from '../../shared/hooks/useLoad';
import { LoadingView } from '../../shared/ui/LoadingView';
import type { LoadState } from '../../shared/hooks/useLoad';
import { formatActivity } from './supportApi';
import type { WorkCardJob, WorkEvent, WorkMessageDetails } from './workCardApi';
import {
  getWorkMessageAction,
  hasUnconfirmedPayment,
  workCardDescriptions,
  workCardTitle,
  workEventLabel,
  workStatusLabel,
} from './workCardFormat';

export function WorkChatMessage({
  event,
  events,
  job,
  operator,
  details,
  onChanged,
  now,
}: {
  event: WorkEvent;
  events: WorkEvent[];
  job: WorkCardJob | null;
  operator: boolean;
  details: WorkMessageDetails;
  onChanged: () => void;
  now: number;
}) {
  const card = workCardDescriptions[event.type];
  const action = getWorkMessageAction(event, events, job, details, now);
  const [agreeing, setAgreeing] = useState(false);
  const [agreeError, setAgreeError] = useState<string | null>(null);
  const agreementInFlight = useRef(false);
  const agreementDialog = useRef<HTMLDialogElement>(null);

  async function confirmQuote() {
    if (!event.quoteId || agreementInFlight.current) return;
    const currentAction = getWorkMessageAction(event, events, job, details);
    if (!currentAction?.available) {
      setAgreeError(currentAction?.label === '기간 만료' ? '견적 유효기간이 만료되었습니다.' : STATE_CHANGED_MESSAGE);
      onChanged();
      return;
    }
    agreementInFlight.current = true;
    setAgreeing(true);
    setAgreeError(null);
    try {
      await agreeQuote(event.quoteId);
      onChanged();
    } catch (error) {
      const failure = toPaymentActionError(error, false);
      setAgreeError(
        failure.message === '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
          ? '견적 동의에 실패했습니다. 다시 시도해 주세요.'
          : failure.message,
      );
      if (failure.refreshJob) onChanged();
    } finally {
      agreementInFlight.current = false;
      setAgreeing(false);
    }
  }
  const quote =
    job?.latestQuote && job.latestQuote.id === event.quoteId
      ? job.latestQuote
      : event.quoteId && details.quotes[event.quoteId]?.jobId === event.jobId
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
  const order =
    event.quoteId &&
    job?.id === event.jobId &&
    job.pendingOrder?.quoteId === event.quoteId
      ? job.pendingOrder
      : null;
  const checkingPayment = Boolean(event.quoteId && job?.id === event.jobId && hasUnconfirmedPayment(job, event.quoteId));
  const waitingLabels: Record<string, string> = {
    '자료 제출하기': '제출 대기 중',
    '자료 재제출하기': '재제출 대기 중',
    '견적 확인 및 동의': '동의 대기 중',
    결제하기: '결제 대기 중',
  };
  let messageText = operator ? (card?.operatorText ?? card?.text) : card?.text;
  let buttonLabel = action?.label;
  if (checkingPayment && ['QUOTE_REGISTERED', 'QUOTE_AGREED', 'QUOTE_EXPIRED'].includes(event.type)) {
    messageText = '결제 결과를 확인 중입니다.';
  }
  if (operator && buttonLabel) {
    buttonLabel = waitingLabels[buttonLabel] ?? buttonLabel;
    if (event.type === 'QUOTE_AGREED') {
      if (action?.label === '결제 완료') {
        messageText = '고객이 제작 결제를 완료했습니다.';
      } else if (action?.label === '기간 만료') {
        messageText = '견적 유효기간이 만료되었습니다.';
      } else if (action?.label === '이전 견적') {
        messageText = '이전 견적에 대한 결제 안내입니다.';
      } else if (order?.status === 'PENDING' || order?.status === 'UNKNOWN') {
        buttonLabel = '결제 확인 중';
      } else if (order?.status === 'CREATED') {
        buttonLabel = '결제 대기 중';
      }
    }
  }
  const fromOperator = [
    'SUBMISSION_REQUESTED',
    'REVISION_REQUESTED',
    'QUOTE_REGISTERED',
    'QUOTE_EXPIRED',
  ].includes(event.type);
  const fromCustomer = [
    'SUBMISSION_RECEIVED',
    'JOB_CANCELED',
    'QUOTE_AGREED',
    'PAYMENT_CONFIRMED',
  ].includes(event.type);
  const alignment = fromOperator
    ? operator
      ? 'right'
      : 'left'
    : fromCustomer
      ? operator
        ? 'left'
        : 'right'
      : 'center';

  return (
    <li className={`support-work-message support-work-message--${alignment}`}>
      <article
        className={`support-work-message-card${operator ? ' support-work-message-card--operator' : ''}${event.type === 'PAYMENT_CONFIRMED' ? ' support-work-message-card--payment-confirmed' : ''}${event.type === 'QUOTE_EXPIRED' ? ' support-work-message-card--quote-expired' : ''}`}
      >
        <strong>{workCardTitle(event.type)}</strong>
        {card ? (
          <p>{messageText}</p>
        ) : (
          <p>{workStatusLabel(event.toStatus) ?? workEventLabel(event.type)}</p>
        )}
        {event.type === 'REVISION_REQUESTED' && event.reason && (
          <p className="support-work-message-reason">
            보완 사유: {event.reason}
          </p>
        )}
        {event.type === 'SUBMISSION_RECEIVED' && submission && (
          <dl className="work-message-details">
            <dt>파일명</dt>
            <dd className="work-message-file-name">{submission.fileName}</dd>
          </dl>
        )}
        {quote &&
          (event.type === 'QUOTE_REGISTERED' ||
            event.type === 'QUOTE_AGREED') && (
            <dl className="work-message-details">
              <dt>견적 금액</dt>
              <dd>
                {quote.amount.toLocaleString('ko-KR')}
                {quote.currency === 'KRW' ? '원' : ` ${quote.currency}`}
              </dd>
              {event.type === 'QUOTE_REGISTERED' && (
                <>
                  <dt>산정 사유</dt>
                  <dd>{quote.reason}</dd>
                </>
              )}
              <dt>견적 상태</dt>
              <dd>
                {checkingPayment
                  ? '결제 확인 중'
                  : action?.label === '기간 만료'
                    ? '만료'
                    : quoteStatusLabel(quote.status)}
              </dd>
              <dt>유효기간</dt>
              <dd>{formatActivity(quote.expiresAt)}</dd>
              {event.type === 'QUOTE_AGREED' && order && (
                <>
                  <dt>결제 유효기간</dt>
                  <dd>{formatActivity(order.expiresAt)}</dd>
                </>
              )}
            </dl>
          )}
        {payment && event.type === 'PAYMENT_CONFIRMED' && (
          <dl className="work-message-details">
            <dt>결제 금액</dt>
            <dd>
              {payment.amount.toLocaleString('ko-KR')}
              {payment.currency === 'KRW' ? '원' : ` ${payment.currency}`}
            </dd>
            <dt>결제 시각</dt>
            <dd>{formatActivity(payment.paidAt)}</dd>
          </dl>
        )}
        {action &&
        !operator &&
        action.available &&
        (event.type === 'SUBMISSION_REQUESTED' ||
          event.type === 'REVISION_REQUESTED') ? (
          <Link
            className="button support-work-message-available"
            to={generatePath(paths.C05, { jobId: event.jobId })}
            state={{ submissionEventId: event.id, roomId: job?.roomId }}
          >
            {buttonLabel}
          </Link>
        ) : action && !operator && action.available && event.type === 'QUOTE_REGISTERED' ? (
          <button
            type="button"
            className="button support-work-message-available support-quote-agree"
            disabled={agreeing}
            onClick={() => agreementDialog.current?.showModal()}
          >
            {agreeing ? '동의 중…' : '견적 동의'}
          </button>
        ) : action &&
          !operator &&
          action.available &&
          event.type === 'QUOTE_AGREED' ? (
          <Link
            className="button support-work-message-available"
            to={generatePath(paths.C06, { jobId: event.jobId })}
          >
            {buttonLabel}
          </Link>
        ) : (
          action && (
          <button
            type="button"
            className={`button${!operator && action.available ? ' support-work-message-available' : ''}`}
            disabled
            title={
              !operator && action.available
                ? '업무 실행 화면 연동 예정'
                : undefined
            }
          >
            {buttonLabel}
          </button>
          )
        )}
        {agreeError && <p className="support-error support-quote-agree-error" role="alert">{agreeError}</p>}
      </article>
      {!operator && event.type === 'QUOTE_REGISTERED' && (
        <ReviewConfirmDialog
          dialog={agreementDialog}
          title="견적에 동의하시겠습니까?"
          message={quote ? (
            <>
              견적 금액 : <strong>{formatAmount(quote.amount, quote.currency)}</strong>
              {`\n산정 사유 : ${quote.reason}\n\n견적에 동의하면 결제가 진행됩니다.\n`}
              <strong>견적 동의는 철회할 수 없습니다.</strong>
            </>
          ) : ''}
          confirmLabel="견적 동의"
          onConfirm={() => void confirmQuote()}
        />
      )}
      <time className="support-message-time" dateTime={event.createdAt}>
        {formatActivity(event.createdAt)}
      </time>
    </li>
  );
}

const stages = [
  { label: '제작 상담', statuses: ['CONSULTING'] },
  {
    label: '자료 제출',
    statuses: ['SUBMISSION_REQUIRED', 'REVISION_REQUIRED'],
  },
  { label: '자료 검토', statuses: ['REVIEWING', 'PAID_REVISION_REVIEW'] },
  { label: '견적 확인 및 동의', statuses: ['QUOTED', 'QUOTE_EXPIRED'] },
  { label: '결제', statuses: [] },
  {
    label: '챗봇 제작 및 검수',
    statuses: [
      'GENERATING',
      'PAID',
      'TESTING',
      'GENERATION_FAILED',
      'TEST_FAILED',
      'INSPECTION',
    ],
  },
  { label: '제작 완료', statuses: ['COMPLETED'] },
];

export function ProductionGuide({
  state,
}: {
  state: LoadState<WorkCardJob | null>;
}) {
  const job = state.status === 'ready' ? state.data : null;
  const checkingPayment = hasUnconfirmedPayment(job);
  const currentStage = job
    ? checkingPayment || ['결제 대기', '결제 확인 중'].includes(job.displayStatus)
      ? 4
      : stages.findIndex((stage) => stage.statuses.includes(job.status))
    : -1;
  return (
    <aside className="work-card-panel production-guide" aria-label="제작 안내">
      <div className="support-work-card production-guide-content">
        <section>
          <h3>현재 진행 상태</h3>
          {state.status === 'loading' && <LoadingView />}
          {state.status === 'error' && (
            <p role="alert">
              {state.httpStatus === 0 ? '서버에 연결할 수 없습니다.' : state.message}
            </p>
          )}
          {state.status === 'ready' && (
            <strong className="production-guide-status">
              {checkingPayment ? '결제 확인 중' : job?.displayStatus ||
                workStatusLabel(job?.status ?? null) ||
                '표시할 현재 업무가 없습니다.'}
            </strong>
          )}
          {job?.pendingOrder && !job.allowedActions.includes('CANCEL_JOB') && (
            <p role="status">결제 결과가 확인될 때까지 신청을 취소할 수 없습니다.</p>
          )}
        </section>
        <section className="production-guide-progress">
          <h3>제작 진행 절차</h3>
          {job?.status === 'CANCELED' && <p role="status">제작 신청이 취소되어 절차가 종료되었습니다.</p>}
          <ol className="production-guide-stages">
            {stages.map((stage, index) => {
              const completed =
                index < currentStage || job?.status === 'COMPLETED';
              return (
                <li
                  key={stage.label}
                  aria-current={index === currentStage ? 'step' : undefined}
                  className={
                    completed ? 'production-guide-stage--completed' : undefined
                  }
                >
                  <span className="production-guide-step" aria-hidden="true">
                    {completed ? '✓' : index + 1}
                  </span>
                  {stage.label}
                </li>
              );
            })}
          </ol>
        </section>
        <section>
          <h3>주의사항</h3>
          <ul className="production-guide-notices">
            <li>운영자 요청 시 자료 제출</li>
            <li>제출 전 개인정보·민감정보 확인</li>
            <li>견적·제작 조건 확인 후 결제</li>
            <li>제작 외 문의는 일반 문의 채팅 이용</li>
          </ul>
        </section>
      </div>
    </aside>
  );
}

export function CancelJobButton({
  job,
  onChanged,
}: {
  job: WorkCardJob | null;
  onChanged: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const backButton = useRef<HTMLButtonElement>(null);
  const inFlight = useRef(false);
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const allowed = job?.allowedActions.includes('CANCEL_JOB') === true;

  async function cancel(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!job || !allowed || inFlight.current) return;
    inFlight.current = true;
    setPending(true);
    setError(null);
    try {
      await jobDetailApi.cancel(job.id, reason.trim());
      dialog.current?.close();
      setReason('');
      onChanged();
    } catch (cause) {
      if (cause instanceof ApiError && cause.code === 'PAYMENT_PENDING') {
        setError('결제 결과가 확인될 때까지 신청을 취소할 수 없습니다.');
        onChanged();
      } else if (cause instanceof ApiError && cause.code === 'INVALID_STATE') {
        setError('현재 작업 상태가 바뀌어 신청을 취소할 수 없습니다.');
        onChanged();
      } else {
        setError(errorMessage(cause, '신청 취소에 실패했습니다. 다시 시도해 주세요.'));
      }
    } finally {
      inFlight.current = false;
      setPending(false);
    }
  }
  return (
    <>
      <button
        type="button"
        className="button support-cancel-job"
        disabled={!allowed}
        onClick={() => {
          setError(null);
          setReason('');
          dialog.current?.showModal();
          backButton.current?.focus();
        }}
      >
        신청 취소
      </button>
      <dialog
        ref={dialog}
        className="support-cancel-dialog"
        aria-labelledby="cancel-job-title"
        onCancel={(event) => {
          if (pending) event.preventDefault();
        }}
      >
        <form onSubmit={(event) => void cancel(event)}>
          <h2 id="cancel-job-title">제작 신청을 취소하시겠습니까?</h2>
          <p>취소하면 현재 제작 절차가 종료됩니다.</p>
          <label>
            취소 사유 (선택)
            <textarea
              rows={3}
              value={reason}
              disabled={pending}
              onChange={(event) => setReason(event.target.value)}
            />
          </label>
          {error && <p className="support-error" role="alert">{error}</p>}
          <div className="support-cancel-dialog-actions">
            <button
              type="button"
              ref={backButton}
              className="button"
              disabled={pending}
              onClick={() => dialog.current?.close()}
              autoFocus
            >
              돌아가기
            </button>
            <button
              type="submit"
              className="button support-cancel-job"
              disabled={!allowed || pending}
            >
              {pending ? '취소 중…' : '신청 취소'}
            </button>
          </div>
        </form>
      </dialog>
    </>
  );
}
