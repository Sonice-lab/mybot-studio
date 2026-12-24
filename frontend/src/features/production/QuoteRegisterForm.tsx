// O06 견적 등록 폼 (API-03-12)
// 성공하면 부모가 성공 안내를 보여 주고 작업 상세·견적 이력을 다시 조회. 실패해도 입력값은 유지
import { useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import type { QuoteView, SubmissionView } from './jobDetailApi';
import { formatAmount } from './jobDetailFormat';
import { ReviewConfirmDialog } from './ReviewConfirmDialog';
import './submissionReview.css';
import {
  REASON_MAX,
  MSG_REASON_EMPTY,
  checkAmount,
  cleanAmountInput,
  registerQuote,
  toRegisterFailure,
} from './quoteRegisterApi';

function formatAmountInKorean(amount: number, separator = ''): string {
  const digits = ['', '일', '이', '삼', '사', '오', '육', '칠', '팔', '구'];
  const units = ['', '십', '백', '천'];
  const groupUnits = ['', '만', '억'];
  const groups: string[] = [];

  for (let groupIndex = 0; amount > 0; groupIndex += 1) {
    const group = amount % 10_000;
    if (group > 0) {
      const text = String(group)
        .split('')
        .map((digit, index, groupDigits) =>
          digit === '0' ? '' : digits[Number(digit)] + units[groupDigits.length - index - 1],
        )
        .filter(Boolean)
        .join(separator);
      groups.unshift(text + groupUnits[groupIndex]);
    }
    amount = Math.floor(amount / 10_000);
  }

  return groups.join(separator) + separator + '원';
}

export function QuoteRegisterForm({
  jobId,
  submission,
  unassigned,
  canRegister,
  onAttempt,
  onRegistered,
  onConflict,
}: {
  jobId: string;
  submission: SubmissionView;
  unassigned: boolean;
  canRegister: boolean;
  onAttempt: () => void;
  onRegistered: (quote: QuoteView) => void;
  onConflict: () => void;
}) {
  const [amountText, setAmountText] = useState('');
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [amountError, setAmountError] = useState<string | null>(null);
  const [reasonError, setReasonError] = useState<string | null>(null);
  const confirmDialog = useRef<HTMLDialogElement>(null);
  const confirmedSubmissionId = useRef<string | null>(null);

  const preview = checkAmount(amountText);
  const showPreview = amountText.trim() !== '' && preview.ok;

  const changeAmount = (event: ChangeEvent<HTMLInputElement>) => {
    setAmountText(cleanAmountInput(event.target.value));
  };

  const confirm = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (pending || !canRegister) return;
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
    if (invalid || !amount.ok) return;

    confirmedSubmissionId.current = submission.id;
    confirmDialog.current?.showModal();
  };

  const submit = async () => {
    if (pending || !canRegister) return;
    if (confirmedSubmissionId.current !== submission.id) {
      setError('대상 제출본이 변경되었습니다. 견적 내용을 다시 확인해 주세요.');
      return;
    }
    const amount = checkAmount(amountText);
    const trimmed = reason.trim();
    if (!amount.ok || !trimmed) return;

    setPending(true);
    onAttempt();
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
      onSubmit={confirm}
      noValidate
      aria-labelledby="o06-form-title"
    >
      <h2 id="o06-form-title">견적 입력</h2>

      <dl className="o06-form__facts">
        <div>
          <dt>대상 제출본</dt>
          <dd>
            v{submission.version}(#{submission.id}) {submission.fileName}
          </dd>
        </div>
        <div>
          <dt>통화</dt>
          <dd>KRW (원)</dd>
        </div>
        <div>
          <dt>유효 기한</dt>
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
          placeholder="1 원 이상 1억 원 이하"
          value={amountText}
          disabled={pending}
          aria-invalid={amountError !== null}
          aria-describedby={
            amountError ? 'o06-amount-help o06-amount-error' : 'o06-amount-help'
          }
          onChange={changeAmount}
        />
        <p id="o06-amount-help" className="o06-muted o06-field-end" aria-live="polite">
          {showPreview && preview.ok && (
            <strong className="o06-preview">
              {formatAmount(preview.value, 'KRW')} ({formatAmountInKorean(preview.value)})
            </strong>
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
        <p id="o06-reason-help" className="o06-muted">
          산정 사유는 고객 상담방과 결제 화면에 그대로 표시됩니다.
        </p>
        <textarea
          id="o06-reason"
          className="o06-input"
          rows={5}
          placeholder="예: 제출 자료의 분량과 테스트 질문 검토 결과를 기준으로 견적을 산정했습니다."
          maxLength={REASON_MAX}
          value={reason}
          disabled={pending}
          aria-invalid={reasonError !== null}
          aria-describedby={
            reasonError ? 'o06-reason-help o06-reason-error' : 'o06-reason-help'
          }
          onChange={(event) => setReason(event.target.value)}
        />
        <div className="o06-field-footer">
          {reasonError && (
            <p id="o06-reason-error" className="o06-error" role="alert">
              {reasonError}
            </p>
          )}
          <p className="o06-muted o06-field-end">
            ({reason.length}/{REASON_MAX} 자)
          </p>
        </div>
      </div>

      {error && (
        <p className="o06-error o06-register-error" role="alert">
          {error}{' '}
          {notFound && <Link to={paths.O02}>제작 목록으로 이동</Link>}
        </p>
      )}

      <p className="o06-actions o06-form-actions">
        <SubmitButton
          className="button o06-primary"
          pending={pending}
          pendingText="등록 중…"
          disabled={!canRegister}
        >
          견적 등록
        </SubmitButton>
      </p>
      <ReviewConfirmDialog
        dialog={confirmDialog}
        title="견적을 등록하시겠습니까?"
        message={preview.ok ? (
          <>
            <strong>작업 : </strong>{`(#${jobId}) ${submission.siteName}\n\n`}
            <strong>견적 금액 : </strong>
            <strong>
              {preview.value.toLocaleString('ko-KR')} 원 ({formatAmountInKorean(preview.value, ' ')})
            </strong>
            {'\n'}<strong>산정 사유 : </strong>{`${reason.trim()}\n\n`}
            <strong>견적 등록 후에는 수정할 수 없습니다.</strong>
          </>
        ) : ''}
        confirmLabel="견적 등록"
        onConfirm={() => void submit()}
      />
    </form>
  );
}
