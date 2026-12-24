// C11 결제 및 환불 내역 (F-PAY-003, API-04-07)
// 환불 신청 버튼은 서버가 준 refundEligible만 따름. 환불 신청 화면(C12)으로 이동만 함
import { Link, useLocation, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { PaymentHistoryTable } from '../../features/payment/PaymentHistoryTable';
import { usePaymentHistory } from '../../features/payment/usePaymentHistory';
import '../../features/payment/paymentHistory.css';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';

export function C11PaymentHistoryPage() {
  const { state, botNames, more, reload, loadMore } = usePaymentHistory();
  const navigate = useNavigate();
  const linkedRefund = useLocation().state as {
    refundId: string;
    paymentIds: string[];
  } | null;

  return (
    <section className="c11-page">
      <header className="c11-header">
        <h1>결제 및 환불 내역</h1>
        <button
          type="button"
          className="button"
          disabled={state.status === 'loading'}
          onClick={reload}
        >
          새로고침
        </button>
      </header>

      <p className="c11-note" role="note">
        결제 상세에서 환불 신청 가능 여부와 신청이 어려운 사유를 확인할 수
        있습니다.
      </p>

      {state.status === 'loading' && (
        <LoadingView message="결제 내역을 불러오는 중입니다…" />
      )}

      {state.status === 'error' && (
        <ErrorView
          message={state.error.message}
          onRetry={state.error.retryable ? reload : undefined}
        />
      )}

      {state.status === 'ready' && state.items.length === 0 && (
        <>
          <EmptyView message="아직 결제 내역이 없습니다. 챗봇 제작 결제나 토큰 충전을 완료하면 이곳에서 확인할 수 있습니다." />
          <div className="c11-empty-links">
            <Link className="button" to={paths.C02}>
              제작 신청하기
            </Link>
            <Link className="button" to={paths.C10}>
              토큰 결제
            </Link>
          </div>
        </>
      )}

      {state.status === 'ready' && state.items.length > 0 && (
        <>
          <div className="c11-table-wrap">
            <PaymentHistoryTable
              items={state.items}
              botNames={botNames}
              linkedRefund={linkedRefund}
              onRefundCanceled={(refundId) => {
                if (linkedRefund?.refundId === refundId) {
                  void navigate(paths.C11, { replace: true, state: null });
                }
                reload();
              }}
            />
          </div>

          {state.nextCursor !== null && (
            <div className="c11-more">
              {more === 'error' && (
                <p className="c11-more-error" role="alert">
                  결제 내역을 더 불러오지 못했습니다. 다시 시도해 주세요.
                </p>
              )}
              <SubmitButton
                type="button"
                className="button"
                pending={more === 'loading'}
                pendingText="불러오는 중…"
                onClick={() => void loadMore()}
              >
                더 보기
              </SubmitButton>
            </div>
          )}
        </>
      )}
    </section>
  );
}
