// C12 환불 신청 폼 (#31, F-REF-001, API-07-01)
// 1차는 최초 제작비 전액 환불만. 자격(제작 완료·플랫폼 귀책·진행 중 환불 없음)은 서버가 판단
// 신청 즉시 챗봇 답변·충전이 멈추므로(BR-REF-05) 보내기 전에 안내
import { useState } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { refundApi } from './refundApi';

const MAX_REASON = 1000;

function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'REFUND_NOT_ELIGIBLE':
        return '이 결제는 환불을 신청할 수 없습니다. 제작이 완료된 최초 제작비만 신청할 수 있고, 이미 진행 중인 환불이 있으면 신청할 수 없습니다.';
      case 'RESOURCE_NOT_FOUND':
        return '결제를 찾을 수 없습니다. 결제 내역에서 다시 신청해 주세요.';
      case 'VALIDATION_FAILED':
        return `환불 사유를 ${MAX_REASON.toLocaleString('ko-KR')}자 이하로 입력해 주세요.`;
      default:
        return error.message;
    }
  }
  return '환불을 신청하지 못했습니다. 다시 시도해 주세요.';
}

export function RefundApplyForm({ paymentId }: { paymentId: string }) {
  const navigate = useNavigate();
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const trimmed = reason.trim();
  const canSubmit =
    trimmed.length > 0 && reason.length <= MAX_REASON && !pending;

  const submit = async () => {
    if (!canSubmit) return;
    setPending(true);
    setError(null);
    try {
      const refund = await refundApi.apply(paymentId, trimmed);
      // 뒤로 가기로 신청 폼에 돌아와 다시 보내지 않도록 기록을 교체
      navigate(generatePath(paths.C12, { refundId: refund.id }), {
        replace: true,
        state: {
          notice:
            '환불 신청을 접수했습니다. 운영자 확인 후 결과를 알려 드립니다.',
        },
      });
    } catch (caught) {
      setError(toMessage(caught));
      setPending(false);
    }
  };

  return (
    <section>
      <header>
        <h1>환불 신청</h1>
        <p>
          <Link className="button" to={paths.C11}>
            결제 내역으로
          </Link>
        </p>
      </header>

      {!paymentId ? (
        <p role="alert">
          환불할 결제를 찾을 수 없습니다. 결제 내역에서 다시 신청해 주세요.
        </p>
      ) : (
        <form
          onSubmit={(event) => {
            event.preventDefault();
            void submit();
          }}
        >
          <dl>
            <dt>결제 번호</dt>
            <dd>{paymentId}</dd>
            <dt>환불 유형</dt>
            <dd>최초 제작비 전액</dd>
          </dl>

          <p>
            정상적으로 제작이 완료된 뒤에는 단순 변심이나 고객 사정으로 환불할
            수 없습니다. 플랫폼 문제로 서비스를 제공받지 못한 경우에만 신청할 수
            있으며, 운영자가 확인한 뒤 승인 또는 반려합니다.
          </p>

          <p>
            <label htmlFor="c12-reason">환불 사유</label>
            <br />
            <textarea
              id="c12-reason"
              rows={6}
              maxLength={MAX_REASON}
              value={reason}
              disabled={pending}
              onChange={(event) => setReason(event.target.value)}
              aria-describedby="c12-reason-count"
            />
            <br />
            <small id="c12-reason-count">
              {reason.length.toLocaleString('ko-KR')} /{' '}
              {MAX_REASON.toLocaleString('ko-KR')}자
            </small>
          </p>

          <p role="note">
            신청하면 승인 전이라도{' '}
            <strong>챗봇 답변과 토큰 충전이 바로 멈춥니다.</strong> 승인 전에
            취소하거나 반려되면 다시 이용할 수 있습니다.
          </p>

          {error && <p role="alert">{error}</p>}

          <p>
            <SubmitButton
              type="submit"
              pending={pending}
              pendingText="신청 중…"
              disabled={!canSubmit}
            >
              환불 신청
            </SubmitButton>
          </p>
        </form>
      )}
    </section>
  );
}
