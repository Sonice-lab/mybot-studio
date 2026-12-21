// O06 견적 등록 폼 (API-03-12)
// 성공하면 부모가 성공 안내를 보여 주고 작업 상세·견적 이력을 다시 조회. 실패해도 입력값은 유지
import { useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import type { QuoteView, SubmissionView } from './jobDetailApi';
import { formatAmount } from './jobDetailFormat';
import {
  REASON_MAX,
  AMOUNT_MAX,
  MSG_REASON_EMPTY,
  checkAmount,
  cleanAmountInput,
  registerQuote,
  toRegisterFailure,
} from './quoteRegisterApi';

export function QuoteRegisterForm({
  jobId,
  submission,
  unassigned,
  onRegistered,
  onConflict,
}: {
  jobId: string;
  submission: SubmissionView;
  unassigned: boolean;
  onRegistered: (quote: QuoteView) => void;
  onConflict: () => void;
}) {
  const [amountText, setAmountText] = useState('');
  const [reason, setReason] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [amountError, setAmountError] = useState<string | null>(null);
  const [reasonError, setReasonError] = useState<string | null>(null);

  const preview = checkAmount(amountText);
  const showPreview = amountText.trim() !== '' && preview.ok;

  const changeAmount = (event: ChangeEvent<HTMLInputElement>) => {
    setAmountText(cleanAmountInput(event.target.value));
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (pending) return;
    setError(null);
    setNotFound(false);
    setAmountError(null);
    setReasonError(null);

    const amount = checkAmount(amountText);
    const trimmed = reason.trim();
    let invalid = false;
    if (!amount.ok) {
      setAmountError(amount.message);
      invalid = true;
    }
    if (trimmed.length === 0) {
      setReasonError(MSG_REASON_EMPTY);
      invalid = true;
    }
    if (invalid || !amount.ok || !confirmed) return;

    setPending(true);
    try {
      const quote = await registerQuote(jobId, {
        submissionId: submission.id,
        amount: amount.value,
        reason: trimmed,
      });
      onRegistered(quote);
    } catch (caught) {
      const failure = toRegisterFailure(caught);
      setError(failure.message || null);
      setAmountError(failure.amountError);
      setReasonError(failure.reasonError);
      setNotFound(failure.notFound);
      if (failure.refetch) onConflict();
    } finally {
      setPending(false);
    }
  };

  return (
    <form
      className="o06-form"
      onSubmit={(event) => void submit(event)}
      noValidate
      aria-labelledby="o06-form-title"
    >
      <h2 id="o06-form-title">견적 입력</h2>

      <dl className="o06-form__facts">
        <div>
          <dt>대상 제출본</dt>
          <dd>
            {submission.version}차 · #{submission.id} · {submission.fileName}
          </dd>
        </div>
        <div>
          <dt>통화</dt>
          <dd>KRW (원)</dd>
        </div>
        <div>
          <dt>유효기간</dt>
          <dd>등록 시각 기준 7일</dd>
        </div>
      </dl>

      {unassigned && (
        <p className="o06-note">등록하면 이 작업의 담당 운영자로 배정됩니다.</p>
      )}

      <div className="o06-field">
        <label htmlFor="o06-amount">견적 금액 (원)</label>
        <input
          id="o06-amount"
          className="o06-input"
          type="text"
          inputMode="numeric"
          autoComplete="off"
          value={amountText}
          disabled={pending}
          aria-invalid={amountError !== null}
          aria-describedby={
            amountError ? 'o06-amount-help o06-amount-error' : 'o06-amount-help'
          }
          onChange={changeAmount}
        />
        <p id="o06-amount-help" className="o06-muted">
          1원 이상 {AMOUNT_MAX.toLocaleString('ko-KR')}원 이하의 정수
          {showPreview && preview.ok && (
            <>
              {' · '}
              <strong className="o06-preview">
                {formatAmount(preview.value, 'KRW')}
              </strong>
            </>
          )}
        </p>
        {amountError && (
          <p id="o06-amount-error" className="o06-error" role="alert">
            {amountError}
          </p>
        )}
      </div>

      <div className="o06-field">
        <label htmlFor="o06-reason">산정 사유</label>
        <textarea
          id="o06-reason"
          className="o06-input"
          rows={5}
          maxLength={REASON_MAX}
          value={reason}
          disabled={pending}
          aria-invalid={reasonError !== null}
          aria-describedby={
            reasonError ? 'o06-reason-help o06-reason-error' : 'o06-reason-help'
          }
          onChange={(event) => setReason(event.target.value)}
        />
        <p id="o06-reason-help" className="o06-muted">
          산정 사유는 고객 상담방과 결제 화면에 그대로 표시됩니다. (
          {reason.length}/{REASON_MAX}자)
        </p>
        {reasonError && (
          <p id="o06-reason-error" className="o06-error" role="alert">
            {reasonError}
          </p>
        )}
      </div>

      <label className="o06-confirm" htmlFor="o06-confirm">
        <input
          id="o06-confirm"
          type="checkbox"
          checked={confirmed}
          disabled={pending}
          onChange={(event) => setConfirmed(event.target.checked)}
        />
        <span>
          견적 금액과 산정 사유를 확인했으며, 등록 후 수정할 수 없음을
          확인했습니다.
        </span>
      </label>

      {error && (
        <p className="o06-error" role="alert">
          {error}{' '}
          {notFound && <Link to={paths.O02}>제작 목록으로 이동</Link>}
        </p>
      )}

      <p className="o06-actions">
        <SubmitButton
          className="button o06-primary"
          pending={pending}
          pendingText="등록 중…"
          disabled={!confirmed}
        >
          견적 등록
        </SubmitButton>
      </p>
    </form>
  );
}
