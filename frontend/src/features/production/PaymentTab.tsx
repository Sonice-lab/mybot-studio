// O03 결제 탭: API-03-03의 pendingOrder·paymentSummary만 표시 (추가 호출 없음)
import { JobDetailStatusBadge } from './JobDetailStatusBadge';
import { EmptyView } from '../../shared/ui/EmptyView';
import type { AdminJobDetail } from './jobDetailApi';
import {
  formatAmount,
  formatDateTime,
  orderStatusLabel,
  paymentStatusLabel,
  textOrDash,
} from './jobDetailFormat';

export function PaymentTab({ job }: { job: AdminJobDetail }) {
  const order = job.pendingOrder;
  const payment = job.paymentSummary;

  return (
    <div>
      {!order && !payment && (
        <EmptyView message="아직 결제 또는 진행 중인 주문 내역이 없습니다." />
      )}

      {order && (
        <>
          <h3>진행 중·미확정 주문</h3>
          <dl className="o03-facts o03-payment-facts">
            <div>
              <dt>주문 ID</dt>
              <dd>{order.id}</dd>
            </div>
            <div>
              <dt>견적 ID</dt>
              <dd>{textOrDash(order.quoteId)}</dd>
            </div>
            <div>
              <dt>상태</dt>
              <dd><JobDetailStatusBadge status={order.status}>{orderStatusLabel(order.status)}</JobDetailStatusBadge></dd>
            </div>
            <div>
              <dt>금액</dt>
              <dd>{formatAmount(order.amount, order.currency)}</dd>
            </div>
            <div>
              <dt>만료 일시</dt>
              <dd>{formatDateTime(order.expiresAt)}</dd>
            </div>
          </dl>
        </>
      )}

      {payment && (
        <>
          <h3>결제 요약</h3>
          <dl className="o03-facts o03-payment-facts">
            <div>
              <dt>결제 ID</dt>
              <dd>{payment.id}</dd>
            </div>
            <div>
              <dt>주문 ID</dt>
              <dd>{payment.orderId}</dd>
            </div>
            <div>
              <dt>금액</dt>
              <dd>{formatAmount(payment.amount, payment.currency)}</dd>
            </div>
            <div>
              <dt>상태</dt>
              <dd><JobDetailStatusBadge status={payment.status}>{paymentStatusLabel(payment.status)}</JobDetailStatusBadge></dd>
            </div>
            <div>
              <dt>결제 일시</dt>
              <dd>{formatDateTime(payment.paidAt)}</dd>
            </div>
          </dl>
        </>
      )}
    </div>
  );
}
