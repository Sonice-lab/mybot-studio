// O03 업무 실행 영역: 서버가 준 allowedActions에 있는 버튼만 보여 줌
// 실행 성공 후에는 부모가 작업 상세(API-03-03)를 다시 조회
import { useState, type FormEvent } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { jobDetailApi, type AdminJobDetail } from './jobDetailApi';
import { hasAction, showQuoteBlockedNotice } from './jobDetailFormat';
import { QuoteBlockedNotice } from './QuoteBlockedNotice';

type Pending = 'none' | 'submission' | 'revision';

const REASON_MAX = 1000;
const MSG_REASSIGNED =
  '다른 운영자가 담당 중인 작업입니다. 최신 상태를 다시 불러왔습니다.';
const MSG_STATE_CHANGED =
  '현재 작업 상태가 바뀌어 처리할 수 없습니다. 최신 상태를 다시 불러왔습니다.';
const MSG_NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const MSG_FORBIDDEN = '이 작업을 처리할 권한이 없습니다.';
const MSG_FAILED = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

interface Failure {
  message: string;
  reasonError?: string;
  refetch: boolean;
  notFound: boolean;
}

function toFailure(error: unknown): Failure {
  const base = { refetch: false, notFound: false };
  if (!(error instanceof ApiError)) return { ...base, message: MSG_FAILED };
  if (error.status === 400) {
    const reasonError =
      error.fieldErrors.find((item) => item.field === 'reason')?.message ??
      error.message;
    return { ...base, message: '', reasonError };
  }
  if (error.status === 403) return { ...base, message: MSG_FORBIDDEN };
  if (error.status === 404)
    return { ...base, message: MSG_NOT_FOUND, notFound: true };
  if (error.status === 409) {
    return {
      ...base,
      refetch: true,
      message:
        error.code === 'ROOM_ASSIGNED_TO_OTHER'
          ? MSG_REASSIGNED
          : MSG_STATE_CHANGED,
    };
  }
  return { ...base, message: MSG_FAILED };
}

export function JobActionPanel({
  job,
  actions,
  onChanged,
}: {
  job: AdminJobDetail;
  actions: readonly string[]; // 비담당 운영자는 빈 배열
  onChanged: () => void;
}) {
  const [pending, setPending] = useState<Pending>('none');
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState<string | null>(null);

  const run = async (
    kind: Exclude<Pending, 'none'>,
    call: () => Promise<unknown>,
    successNotice: string,
  ) => {
    setPending(kind);
    setNotice(null);
    setError(null);
    setNotFound(false);
    setReasonError(null);
    try {
      await call();
      setNotice(successNotice);
      if (kind === 'revision') setReason('');
      onChanged();
    } catch (caught) {
      const failure = toFailure(caught);
      if (failure.message) setError(failure.message);
      if (failure.reasonError) setReasonError(failure.reasonError);
      setNotFound(failure.notFound);
      if (failure.refetch) onChanged();
    } finally {
      setPending('none');
    }
  };

  const requestSubmission = () =>
    void run(
      'submission',
      () => jobDetailApi.requestSubmission(job.id),
      '고객에게 자료 제출을 요청했습니다.',
    );

  const requestRevision = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (reason.trim().length === 0) {
      setError(null);
      setReasonError('보완 요청 사유를 입력해 주세요.');
      return;
    }
    void run(
      'revision',
      () => jobDetailApi.requestRevision(job.id, reason.trim()),
      '고객에게 자료 보완을 요청했습니다.',
    );
  };

  const busy = pending !== 'none';
  const canSubmission = hasAction(actions, 'REQUEST_SUBMISSION');
  const canRevision = hasAction(actions, 'REQUEST_REVISION');
  const canQuote = hasAction(actions, 'REGISTER_QUOTE');
  const hasAny = canSubmission || canRevision || canQuote;

  return (
    <section className="o03-card" aria-labelledby="o03-action-title">
      <h2 id="o03-action-title">업무 실행</h2>

      {notice && <p role="status">{notice}</p>}
      {error && (
        <p className="o03-error" role="alert">
          {error}{' '}
          {notFound && (
            <Link to={paths.O02}>제작 목록으로 이동</Link>
          )}
        </p>
      )}

      {!hasAny && <p>지금 실행할 수 있는 업무가 없습니다.</p>}

      {canSubmission && (
        <p>
          <SubmitButton
            type="button"
            className="button o03-primary"
            pending={pending === 'submission'}
            disabled={busy}
            pendingText="요청 중…"
            onClick={requestSubmission}
          >
            자료 제출 요청
          </SubmitButton>
        </p>
      )}

      {canRevision && (
        <form className="o03-form" onSubmit={requestRevision} noValidate>
          <label htmlFor="o03-reason">
            보완 사유 (고객에게 안내됩니다, 최대 {REASON_MAX} 자)
          </label>
          <textarea
            id="o03-reason"
            className="o03-input"
            rows={4}
            maxLength={REASON_MAX}
            value={reason}
            disabled={busy}
            aria-invalid={reasonError !== null}
            aria-describedby={reasonError ? 'o03-reason-error' : undefined}
            onChange={(event) => setReason(event.target.value)}
          />
          {reasonError && (
            <p id="o03-reason-error" className="o03-error" role="alert">
              {reasonError}
            </p>
          )}
          <p>
            <SubmitButton
              className="button o03-primary"
              pending={pending === 'revision'}
              disabled={busy}
              pendingText="요청 중…"
            >
              자료 보완 요청
            </SubmitButton>
          </p>
        </form>
      )}

      {canQuote && (
        <p>
          <Link
            className="button o03-primary"
            to={generatePath(paths.O06, { jobId: job.id })}
          >
            견적 등록
          </Link>
        </p>
      )}

      {showQuoteBlockedNotice(actions) && (
        <QuoteBlockedNotice jobId={job.id} submission={job.latestSubmission} />
      )}
    </section>
  );
}
