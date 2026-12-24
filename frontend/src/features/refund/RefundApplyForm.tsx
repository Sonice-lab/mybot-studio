// C12 환불 신청 폼 (#31, F-REF-001, API-07-01)
// 최초 환불: 제작비와 토큰 충전 결제 전액(사용분 포함). 자격(제작 완료·플랫폼 귀책·진행 중 환불 없음)은 서버가 판단
// 신청 즉시 챗봇 답변·충전이 멈추므로(BR-REF-05) 보내기 전에 안내
import { useEffect, useState } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { refundApi } from './refundApi';
import type { RefundTargetPayment } from './types.ts';
import '../../shared/ui/screen.css';
import './refundPage.css';

const MAX_REASON = 1000;

function toMessage(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'REFUND_NOT_ELIGIBLE':
        return '이 결제는 지금 환불을 신청할 수 없습니다. 결제 상태가 바뀌었을 수 있으니 새로고침해 주세요.';
      case 'REFUND_BLOCKED':
      case 'INVALID_STATE':
        return '이 챗봇에 진행 중인 환불이 있거나 서비스가 종료되어 신청할 수 없습니다.';
      case 'RESOURCE_NOT_FOUND':
        return '결제를 찾을 수 없습니다. 결제 내역에서 다시 신청해 주세요.';
      case 'VALIDATION_FAILED':
        return `신청 사유를 ${MAX_REASON.toLocaleString('ko-KR')} 자 이하로 입력해 주세요.`;
      default:
        return error.message;
    }
  }
  return '환불을 신청하지 못했습니다. 다시 시도해 주세요.';
}

// #39 refundIneligibleReason → 안내 문구 (서버 RefundEligibilityService.IneligibleReason)
function ineligibleMessage(reason: string | null): string {
  switch (reason) {
    case 'TOKENS_USED':
      return '이미 사용했거나 사용 중인 토큰이 있어 환불할 수 없습니다. 한 개도 쓰지 않은 충전 건만 환불할 수 있습니다.';
    case 'REFUND_REQUEST_BLOCKS_APPLICATION':
      return '이 결제는 환불이 진행 중이거나 끝났습니다.';
    case 'PRODUCTION_NOT_COMPLETED':
      return '제작이 끝나지 않은 결제는 신청할 수 없습니다. 상담방에서 문의해 주세요.';
    case 'NOT_INITIAL_PRODUCTION':
      return '최초 제작비만 신청할 수 있습니다.';
    case 'NO_REFUNDABLE_BALANCE':
    case 'PAYMENT_ALREADY_REFUNDED':
      return '이미 환불된 결제입니다.';
    case 'PAYMENT_NOT_PAID':
      return '결제가 완료되지 않았습니다.';
    default:
      return '이 결제는 환불 신청 대상이 아닙니다.';
  }
}

type PaymentState =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'ready'; payment: RefundTargetPayment };

export function RefundApplyForm({ paymentId }: { paymentId: string }) {
  const navigate = useNavigate();
  const [reason, setReason] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [paymentState, setPaymentState] = useState<PaymentState>({
    status: 'loading',
  });

  useEffect(() => {
    if (!paymentId) return;
    let cancelled = false;
    void (async () => {
      try {
        const payment = await refundApi.getPayment(paymentId);
        if (!cancelled) setPaymentState({ status: 'ready', payment });
      } catch {
        if (!cancelled) setPaymentState({ status: 'error' });
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [paymentId]);

  const payment = paymentState.status === 'ready' ? paymentState.payment : null;
  const isToken = payment?.kind === 'TOKEN';

  const trimmed = reason.trim();
  const canSubmit =
    payment !== null &&
    payment.refundEligible &&
    trimmed.length > 0 &&
    reason.length <= MAX_REASON &&
    !pending;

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
    <section className="screen c12-refund c12-apply">
      <header className="screen__header">
        <h1>환불 신청</h1>
        <p className="screen__actions">
          <Link className="button" to={paths.C11}>
            결제 내역
          </Link>
        </p>
      </header>

      {!paymentId ? (
        <p className="screen-alert" role="alert">
          환불할 결제를 찾을 수 없습니다. 결제 내역에서 다시 신청해 주세요.
        </p>
      ) : (
        <form
          className="screen-card c12-refund__card"
          onSubmit={(event) => {
            event.preventDefault();
            void submit();
          }}
        >
          {paymentState.status === 'loading' && (
            <p className="screen-note" role="status">
              결제 정보를 불러오는 중…
            </p>
          )}
          {paymentState.status === 'error' && (
            <p className="screen-alert" role="alert">
              결제 정보를 불러오지 못했습니다. 결제 내역에서 다시 신청해 주세요.
            </p>
          )}

          {payment && (
            <>
              <dl className="c12-apply__summary">
                <div>
                  <dt>결제 정보</dt>
                  <dd>
                    {payment.productName} ·{' '}
                    {payment.amount.toLocaleString('ko-KR')}원
                  </dd>
                </div>
                <div>
                  <dt>환불 유형</dt>
                  <dd>
                    {isToken
                      ? '토큰 충전 건 전액'
                      : '제작비와 토큰 충전 결제 전액'}
                  </dd>
                </div>
              </dl>

              {isToken ? (
                <p className="screen-note c12-apply__policy">
                  한 개도 사용하지 않은 충전 건만 전액 환불할 수 있습니다.
                  운영자가 확인한 뒤 승인 또는 반려합니다.
                </p>
              ) : (
                <p className="screen-note c12-apply__policy">
                  정상적으로 제작이 완료된 뒤에는 단순 변심이나 고객 사정으로
                  환불할 수 없습니다. 플랫폼 문제로 서비스를 제공받지 못한
                  경우에만 신청할 수 있으며, 운영자가 확인한 뒤 승인 또는
                  반려합니다.
                </p>
              )}

              {!payment.refundEligible && (
                <p className="screen-alert" role="alert">
                  {ineligibleMessage(payment.refundIneligibleReason)}
                </p>
              )}
            </>
          )}

          <div className="screen-field">
            <label htmlFor="c12-reason">신청 사유</label>
            <textarea
              id="c12-reason"
              rows={4}
              maxLength={MAX_REASON}
              value={reason}
              disabled={pending}
              onChange={(event) => setReason(event.target.value)}
              aria-describedby="c12-reason-count"
            />
            <small id="c12-reason-count" className="screen-note">
              {reason.length.toLocaleString('ko-KR')} /{' '}
              {MAX_REASON.toLocaleString('ko-KR')} 자
            </small>
          </div>

          {payment && (
            <p className="screen-status" role="note">
              {isToken ? (
                <>
                  신청하면 승인 전이라도 이 충전 건의 토큰은 사용이 멈춥니다.
                  다른 토큰과 챗봇은 그대로 이용할 수 있고, 승인 전에 취소하거나
                  반려되면 다시 사용할 수 있습니다.
                </>
              ) : (
                <>
                  환불 신청과 동시에 챗봇과 토큰 사용이 제한됩니다. 환불 승인
                  전에 취소하거나 환불이 반려된 이후에 다시 사용 가능합니다.
                </>
              )}
            </p>
          )}

          {error && (
            <p className="screen-alert" role="alert">
              {error}
            </p>
          )}

          <div className="screen__actions c12-refund__actions">
            <SubmitButton
              type="submit"
              className="button c12-refund__primary"
              pending={pending}
              pendingText="신청 중…"
              disabled={!canSubmit}
            >
              환불 신청
            </SubmitButton>
          </div>
        </form>
      )}
    </section>
  );
}
