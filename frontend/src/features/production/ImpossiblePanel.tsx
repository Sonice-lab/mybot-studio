// O03 제작 불가 판정·철회 (#80, API-05-09·10). 버튼은 서버가 준 allowedActions로만 보여 줌
// - [제작 불가]: 사유 필수 → 확인 단계(환불 승인 후에는 철회가 어려울 수 있음 안내) → 판정
// - [판정 철회]: 서버가 환불 시작 전이라고 판단할 때만 보임, 사유 필수
import { useState, type FormEvent } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { jobDetailApi } from './jobDetailApi';
import { hasAction } from './jobDetailFormat';

type Pending = 'none' | 'impossible' | 'withdraw';

const REASON_MAX = 500; // 서버 제한(API-05-09·10)과 같음
const MSG_REASSIGNED =
  '다른 운영자가 담당 중인 작업입니다. 최신 상태를 다시 불러왔습니다.';
const MSG_STATE_CHANGED =
  '현재 작업 상태가 바뀌어 처리할 수 없습니다. 최신 상태를 다시 불러왔습니다. 환불이 이미 시작됐다면 철회할 수 없습니다.';
const MSG_NOT_FOUND = '제작 작업을 찾을 수 없습니다.';
const MSG_FORBIDDEN = '이 작업을 처리할 권한이 없습니다.';
const MSG_FAILED = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

function failureMessage(error: unknown): { message: string; refetch: boolean } {
  if (!(error instanceof ApiError)) {
    return { message: MSG_FAILED, refetch: false };
  }
  if (error.status === 400) return { message: error.message, refetch: false };
  if (error.status === 403) return { message: MSG_FORBIDDEN, refetch: false };
  if (error.status === 404) return { message: MSG_NOT_FOUND, refetch: false };
  if (error.status === 409) {
    return {
      message:
        error.code === 'ROOM_ASSIGNED_TO_OTHER'
          ? MSG_REASSIGNED
          : MSG_STATE_CHANGED,
      refetch: true,
    };
  }
  return { message: MSG_FAILED, refetch: false };
}

export function ImpossiblePanel({
  jobId,
  actions,
  onChanged,
}: {
  jobId: string;
  actions: readonly string[]; // 비담당 운영자는 빈 배열
  onChanged: () => void;
}) {
  const [pending, setPending] = useState<Pending>('none');
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState<string | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [withdrawReason, setWithdrawReason] = useState('');
  const [withdrawReasonError, setWithdrawReasonError] = useState<string | null>(
    null,
  );

  const canImpossible = hasAction(actions, 'MARK_IMPOSSIBLE');
  const canWithdraw = hasAction(actions, 'WITHDRAW_IMPOSSIBLE');
  const busy = pending !== 'none';

  const run = async (
    kind: Exclude<Pending, 'none'>,
    call: () => Promise<unknown>,
    successNotice: string,
  ) => {
    setPending(kind);
    setNotice(null);
    setError(null);
    try {
      await call();
      setNotice(successNotice);
      if (kind === 'impossible') setReason('');
      else setWithdrawReason('');
      onChanged();
    } catch (caught) {
      const failure = failureMessage(caught);
      setError(failure.message);
      if (failure.refetch) onChanged();
    } finally {
      setPending('none');
      setConfirming(false);
    }
  };

  // 사유가 있어야 확인 단계로 넘어감
  const askImpossible = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (reason.trim().length === 0) {
      setReasonError('제작 불가 사유를 입력해 주세요.');
      return;
    }
    setReasonError(null);
    setConfirming(true);
  };

  const markImpossible = () =>
    void run(
      'impossible',
      () => jobDetailApi.markImpossible(jobId, reason.trim()),
      '제작 불가로 판정했습니다. 환불 요청이 자동 등록되었으니 환불 화면에서 승인해 주세요.',
    );

  const withdrawImpossible = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (withdrawReason.trim().length === 0) {
      setWithdrawReasonError('철회 사유를 입력해 주세요.');
      return;
    }
    setWithdrawReasonError(null);
    void run(
      'withdraw',
      () => jobDetailApi.withdrawImpossible(jobId, withdrawReason.trim()),
      '제작 불가 판정을 철회했습니다. 판정 전 상태로 제작이 이어집니다.',
    );
  };

  // 실행할 수 있는 동작이 없고 알릴 결과도 없으면 아무것도 그리지 않음
  if (!canImpossible && !canWithdraw && !notice && !error) return null;

  return (
    <section className="o03-card" aria-labelledby="o03-impossible-title">
      <h2 id="o03-impossible-title">제작 불가 판정</h2>

      {notice && <p role="status">{notice}</p>}
      {error && (
        <p className="o03-error" role="alert">
          {error}
        </p>
      )}

      {canImpossible && (
        <form className="o03-form" onSubmit={askImpossible} noValidate>
          <label htmlFor="o03-impossible-reason">
            제작 불가 사유 (운영자만 볼 수 있습니다, 최대 {REASON_MAX}자)
          </label>
          <textarea
            id="o03-impossible-reason"
            className="o03-input"
            rows={3}
            maxLength={REASON_MAX}
            value={reason}
            disabled={busy}
            aria-invalid={reasonError !== null}
            aria-describedby={
              reasonError ? 'o03-impossible-reason-error' : undefined
            }
            onChange={(event) => {
              setReason(event.target.value);
              setConfirming(false); // 사유를 고치면 확인을 다시 받음
            }}
          />
          {reasonError && (
            <p
              id="o03-impossible-reason-error"
              className="o03-error"
              role="alert"
            >
              {reasonError}
            </p>
          )}
          {!confirming ? (
            <p>
              <button type="submit" className="button" disabled={busy}>
                제작 불가
              </button>
            </p>
          ) : (
            <div role="group" aria-label="제작 불가 판정 확인">
              <p role="alert">
                <strong>
                  제작 불가로 판정하면 제작이 중단되고 환불 요청이 자동
                  등록됩니다. 환불을 승인하면 약 10초 안에 환불이 시작되어,
                  승인 후에는 철회가 어려울 수 있습니다. 판정할까요?
                </strong>
              </p>
              <p>
                <SubmitButton
                  type="button"
                  className="button o03-primary"
                  pending={pending === 'impossible'}
                  disabled={busy}
                  pendingText="판정 중…"
                  onClick={markImpossible}
                >
                  판정 확인
                </SubmitButton>{' '}
                <button
                  type="button"
                  className="button"
                  disabled={busy}
                  onClick={() => setConfirming(false)}
                >
                  취소
                </button>
              </p>
            </div>
          )}
        </form>
      )}

      {canWithdraw && (
        <form className="o03-form" onSubmit={withdrawImpossible} noValidate>
          <label htmlFor="o03-withdraw-reason">
            판정 철회 사유 (운영자만 볼 수 있습니다, 최대 {REASON_MAX}자)
          </label>
          <textarea
            id="o03-withdraw-reason"
            className="o03-input"
            rows={3}
            maxLength={REASON_MAX}
            value={withdrawReason}
            disabled={busy}
            aria-invalid={withdrawReasonError !== null}
            aria-describedby={
              withdrawReasonError ? 'o03-withdraw-reason-error' : undefined
            }
            onChange={(event) => setWithdrawReason(event.target.value)}
          />
          {withdrawReasonError && (
            <p
              id="o03-withdraw-reason-error"
              className="o03-error"
              role="alert"
            >
              {withdrawReasonError}
            </p>
          )}
          <p className="o03-muted">
            환불이 시작되기 전에만 철회할 수 있습니다. 철회하면 환불 요청이
            종료되고 판정 전 상태로 제작이 이어집니다.
          </p>
          <p>
            <SubmitButton
              className="button o03-primary"
              pending={pending === 'withdraw'}
              disabled={busy}
              pendingText="철회 중…"
            >
              판정 철회
            </SubmitButton>
          </p>
        </form>
      )}
    </section>
  );
}
