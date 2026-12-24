// O05 자료 보완 요청 폼 (API-03-09)
// 성공하면 부모가 상담방으로 이동하고, 충돌 시 작업 상태를 갱신한다.
import { useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { jobDetailApi } from './jobDetailApi';
import { ReviewConfirmDialog } from './ReviewConfirmDialog';

const REASON_MAX = 1000;
const MSG_EMPTY = '보완 요청 사유를 입력해 주세요.';
const MSG_REASSIGNED =
  '다른 운영자가 담당 중인 작업입니다. 최신 상태를 확인해 주세요.';
const MSG_STATE_CHANGED =
  '현재 작업 상태가 바뀌어 처리할 수 없습니다. 최신 상태를 확인해 주세요.';
const MSG_NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const MSG_FORBIDDEN = '이 작업을 처리할 권한이 없습니다.';
const MSG_FAILED = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

interface Failure {
  message: string;
  reasonError: string | null;
  refetch: boolean;
  notFound: boolean;
}

function toFailure(error: unknown): Failure {
  const base = { reasonError: null, refetch: false, notFound: false };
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

// onSucceeded: 요청 성공(성공 안내는 부모가 보여 줌, 폼은 곧 사라질 수 있음)
// onConflict: 409 → 부모가 작업 상세를 다시 조회
export function RevisionRequestForm({
  jobId,
  onSucceeded,
  onConflict,
  quoteAction,
}: {
  jobId: string;
  onSucceeded: () => void;
  onConflict: (message: string) => void;
  quoteAction?: ReactNode;
}) {
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [reasonError, setReasonError] = useState<string | null>(null);
  const confirmDialog = useRef<HTMLDialogElement>(null);

  const confirm = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (pending) return;
    setError(null);
    setNotFound(false);
    setReasonError(null);

    const trimmed = reason.trim();
    if (trimmed.length === 0) {
      setReasonError(MSG_EMPTY);
      return;
    }
    confirmDialog.current?.showModal();
  };

  const submit = async () => {
    if (pending) return;
    setPending(true);
    try {
      await jobDetailApi.requestRevision(jobId, reason.trim());
      setReason('');
      onSucceeded();
    } catch (caught) {
      const failure = toFailure(caught);
      if (failure.message) setError(failure.message);
      setReasonError(failure.reasonError);
      setNotFound(failure.notFound);
      if (failure.refetch) onConflict(failure.message);
    } finally {
      setPending(false);
    }
  };

  return (
    <form className="o05-form" onSubmit={confirm} noValidate>
      <label htmlFor="o05-reason">
        보완 사유
      </label>
      <p id="o05-reason-help" className="o05-muted o05-reason-help">
        보완 사유는 고객에게 안내됩니다.
      </p>
      <textarea
        id="o05-reason"
        className="o05-input"
        rows={4}
        maxLength={REASON_MAX}
        placeholder="예: 제출 자료에 서비스 이용 안내가 누락되어 있습니다."
        value={reason}
        disabled={pending}
        aria-invalid={reasonError !== null}
        aria-describedby={reasonError ? 'o05-reason-help o05-reason-error' : 'o05-reason-help'}
        onChange={(event) => setReason(event.target.value)}
      />
      <div className="o05-reason-footer">
        {reasonError && (
          <p id="o05-reason-error" className="o05-error" role="alert">
            {reasonError}
          </p>
        )}
        <p className="o05-muted o05-reason-count">
          ({reason.length}/{REASON_MAX} 자)
        </p>
      </div>
      {error && (
        <p className="o05-error" role="alert">
          {error} {notFound && <Link to={paths.O02}>제작 목록으로 이동</Link>}
        </p>
      )}
      <div className="o05-decision-actions">
        <SubmitButton
          className="button"
          pending={pending}
          pendingText="요청 중…"
        >
          자료 보완 요청
        </SubmitButton>
        {quoteAction}
      </div>
      <ReviewConfirmDialog
        dialog={confirmDialog}
        title="자료 보완을 요청하시겠습니까?"
        message={`보완 사유 : ${reason.trim()}`}
        confirmLabel="자료 보완 요청"
        onConfirm={() => void submit()}
      />
    </form>
  );
}
