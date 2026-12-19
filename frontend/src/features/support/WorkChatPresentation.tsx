import { useRef } from 'react';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import type { LoadState } from '../../shared/hooks/useLoad';
import { formatActivity } from './supportApi';
import type { WorkCardJob, WorkEvent } from './workCardApi';
import {
  compareWorkTime,
  workEventLabel,
  workStatusLabel,
} from './workCardFormat';

const requestCards: Record<
  string,
  { title: string; text: string; action: string }
> = {
  SUBMISSION_REQUESTED: {
    title: '자료 제출 요청',
    text: '제작에 필요한 자료를 제출해 주세요.',
    action: '자료 제출하기',
  },
  REVISION_REQUESTED: {
    title: '자료 보완 요청',
    text: '제출 자료를 보완한 뒤 다시 제출해 주세요.',
    action: '자료 재제출하기',
  },
  QUOTE_REGISTERED: {
    title: '제작 견적 안내',
    text: '제작 견적이 등록되었습니다.',
    action: '견적 확인 및 동의',
  },
};

export function WorkChatMessage({
  event,
  events,
  job,
  operator,
}: {
  event: WorkEvent;
  events: WorkEvent[];
  job: WorkCardJob | null;
  operator: boolean;
}) {
  const card = requestCards[event.type];
  const later = events.filter((item) => {
    if (item.jobId !== event.jobId) return false;
    const order = compareWorkTime(item.createdAt, event.createdAt);
    return order > 0 || (order === 0 && BigInt(item.id) > BigInt(event.id));
  });
  const superseded = later.some(
    (item) => item.type === event.type || item.type === 'JOB_CANCELED',
  );
  const submitted =
    event.type !== 'QUOTE_REGISTERED' &&
    later.some((item) => item.type === 'SUBMISSION_RECEIVED');
  const current = job?.id === event.jobId && !superseded;
  const available =
    current &&
    !submitted &&
    ((event.type === 'SUBMISSION_REQUESTED' &&
      job.status === 'SUBMISSION_REQUIRED' &&
      job.allowedActions.includes('SUBMIT_MATERIALS')) ||
      (event.type === 'REVISION_REQUESTED' &&
        job.status === 'REVISION_REQUIRED' &&
        job.allowedActions.includes('SUBMIT_MATERIALS')));
  let buttonLabel = card?.action;
  if (submitted)
    buttonLabel =
      event.type === 'REVISION_REQUESTED' ? '재제출 완료' : '제출 완료';
  else if (
    event.type === 'QUOTE_REGISTERED' &&
    current &&
    job.status === 'QUOTE_EXPIRED'
  )
    buttonLabel = '기간 만료';
  else if (superseded || (job && job.id !== event.jobId))
    buttonLabel = '이전 요청';

  const fromOperator = [
    'SUBMISSION_REQUESTED',
    'REVISION_REQUESTED',
    'QUOTE_REGISTERED',
  ].includes(event.type);
  const fromCustomer = [
    'SUBMISSION_RECEIVED',
    'JOB_CANCELED',
    'QUOTE_AGREED',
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
        className={`support-work-message-card${operator ? ' support-work-message-card--operator' : ''}`}
      >
        <strong>{card?.title ?? workEventLabel(event.type)}</strong>
        {card ? (
          <p>{card.text}</p>
        ) : (
          <p>{workStatusLabel(event.toStatus) ?? workEventLabel(event.type)}</p>
        )}
        {event.type === 'REVISION_REQUESTED' && event.reason && (
          <p className="support-work-message-reason">
            보완 사유: {event.reason}
          </p>
        )}
        {card && (
          <button
            type="button"
            className={`button${!operator && available ? ' support-work-message-available' : ''}`}
            disabled
            title={!operator && available ? '제출 화면 연동 예정' : undefined}
          >
            {buttonLabel}
          </button>
        )}
      </article>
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
  { label: '결제', statuses: ['PAID'] },
  {
    label: '챗봇 제작 및 검수',
    statuses: [
      'GENERATING',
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
  reload,
}: {
  state: LoadState<WorkCardJob | null>;
  reload: () => void;
}) {
  const job = state.status === 'ready' ? state.data : null;
  const currentStage = job
    ? stages.findIndex((stage) => stage.statuses.includes(job.status))
    : -1;
  return (
    <aside className="work-card-panel production-guide" aria-label="제작 안내">
      <div className="support-work-card production-guide-content">
        <section>
          <h3>현재 진행 상태</h3>
          {state.status === 'loading' && <LoadingView />}
          {state.status === 'error' && (
            <ErrorView message={state.message} onRetry={reload} />
          )}
          {state.status === 'ready' && (
            <strong className="production-guide-status">
              {job?.displayStatus ||
                workStatusLabel(job?.status ?? null) ||
                '표시할 현재 업무가 없습니다.'}
            </strong>
          )}
        </section>
        <section className="production-guide-progress">
          <h3>제작 진행 절차</h3>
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

export function CancelJobPreview({ allowed }: { allowed: boolean }) {
  const dialog = useRef<HTMLDialogElement>(null);
  return (
    <>
      <button
        type="button"
        className="button support-cancel-job"
        disabled={!allowed}
        onClick={() => dialog.current?.showModal()}
      >
        신청 취소
      </button>
      <dialog
        ref={dialog}
        className="support-cancel-dialog"
        aria-labelledby="cancel-job-title"
      >
        <form method="dialog">
          <h2 id="cancel-job-title">제작 신청을 취소하시겠습니까?</h2>
          <p>취소하면 현재 제작 절차가 종료됩니다.</p>
          <label>
            취소 사유 (선택)
            <textarea rows={3} />
          </label>
          <p className="support-cancel-preview-note">
            신청 취소 처리는 후속 기능에서 연결됩니다.
          </p>
          <div className="support-cancel-dialog-actions">
            <button className="button" value="cancel" autoFocus>
              돌아가기
            </button>
            <button
              type="button"
              className="button support-cancel-job"
              disabled
            >
              신청 취소
            </button>
          </div>
        </form>
      </dialog>
    </>
  );
}
