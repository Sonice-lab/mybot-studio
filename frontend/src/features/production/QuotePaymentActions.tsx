import '../payment/paymentNotice.css';
import { useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { EMPTY_TOKEN_CODE, requestPgPayment } from '../payment/pgPayment';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import {
  formatAmount,
  formatDateTime,
  orderStatusLabel,
} from './jobDetailFormat';
import {
  confirmPaymentOrder,
  createQuoteOrder,
  getPaymentOrder,
  type CustomerJobDetail,
  type OrderView,
} from './productionPaymentApi';
import {
  CHECKING_MESSAGE,
  PG_CANCELED_MESSAGE,
  PG_FAILED_MESSAGE,
  PG_NO_TOKEN_MESSAGE,
  STATE_CHANGED_MESSAGE,
  UNCONFIRMED_MESSAGE,
  hasCustomerPaymentAction,
  mockPaymentToken,
  toPaymentActionError,
  type PageNotice,
} from './productionPaymentFormat';

type Running = 'pay' | 'continue' | 'check';

interface QuotePaymentActionsProps {
  job: CustomerJobDetail;
  notice: PageNotice | null;
  onNotice: (notice: PageNotice | null) => void;
  onRefresh: (withQuotes: boolean) => void;
  onPaid: () => void;
}

function PendingOrderSummary({ job }: { job: CustomerJobDetail }) {
  const order = job.pendingOrder;
  if (!order) return null;
  return (
    <dl className="c06-details">
      <div>
        <dt>주문 번호</dt>
        <dd>#{order.id}</dd>
      </div>
      <div>
        <dt>주문 상태</dt>
        <dd>{orderStatusLabel(order.status)}</dd>
      </div>
      <div>
        <dt>결제 금액</dt>
        <dd>{formatAmount(order.amount, order.currency)}</dd>
      </div>
      <div>
        <dt>주문 만료 일시</dt>
        <dd>{formatDateTime(order.expiresAt)}</dd>
      </div>
    </dl>
  );
}

// 버튼은 서버가 준 allowedActions만 보고 보여 줌 (상태 문자열·pendingOrder 유무로 판단하지 않음)
export function QuotePaymentActions({
  job,
  notice,
  onNotice,
  onRefresh,
  onPaid,
}: QuotePaymentActionsProps) {
  const [running, setRunning] = useState<Running | null>(null);
  const [activeOrder, setActiveOrder] = useState<OrderView | null>(null);
  const [confirmationStarted, setConfirmationStarted] = useState(false);

  const quote = job.latestQuote;
  const pendingOrder = activeOrder ?? job.pendingOrder;
  const mockOrder =
    !confirmationStarted &&
    activeOrder?.pgCheckout === null &&
    activeOrder.status === 'CREATED'
      ? activeOrder
      : null;
  const checking = activeOrder !== null && !mockOrder;
  const needsAgreement =
    quote !== null &&
    hasCustomerPaymentAction(job.allowedActions, 'AGREE_QUOTE');
  const canCreate =
    !activeOrder &&
    quote !== null &&
    !needsAgreement &&
    hasCustomerPaymentAction(job.allowedActions, 'CREATE_PAYMENT_ORDER');
  const canContinue =
    !mockOrder &&
    !checking &&
    pendingOrder !== null &&
    hasCustomerPaymentAction(job.allowedActions, 'CONTINUE_PAYMENT');
  const canCheck =
    !mockOrder &&
    pendingOrder !== null &&
    (checking ||
      hasCustomerPaymentAction(job.allowedActions, 'CHECK_PAYMENT_RESULT'));

  // 승인 결과: 200 + PAID 일 때만 성공. 그 외(202)는 미확정으로 안내하고 다시 조회
  const settle = (order: OrderView) => {
    setConfirmationStarted(
      order.status === 'PENDING' || order.status === 'UNKNOWN',
    );
    setActiveOrder(
      order.status === 'PENDING' || order.status === 'UNKNOWN' ? order : null,
    );
    if (order.status === 'PAID') {
      onPaid();
      return;
    }
    onNotice(
      order.status === 'PENDING' || order.status === 'UNKNOWN'
        ? { kind: 'status', text: UNCONFIRMED_MESSAGE }
        : {
            kind: 'alert',
            text:
              order.status === 'EXPIRED'
                ? '결제 주문의 유효시간이 만료되었습니다.'
                : `결제 상태: ${orderStatusLabel(order.status)}`,
          },
    );
    onRefresh(false);
  };

  const pay = async (order: OrderView) => {
    // 포트원 설정이 없는 로컬은 pgCheckout이 null → 모의 토큰으로 확정
    if (order.pgCheckout === null) {
      setActiveOrder(order);
      return;
    }
    const result = await requestPgPayment({
      pgCheckout: order.pgCheckout,
      paymentId: order.pgPaymentId,
      orderName: '챗봇 제작',
      amount: order.amount,
    });
    if (result.kind === 'paid') {
      setActiveOrder(order);
      setConfirmationStarted(true);
      const confirmed = await confirmPaymentOrder(
        order.id,
        result.paymentToken,
      );
      setActiveOrder(confirmed);
      settle(await getPaymentOrder(order.id));
    } else if (result.kind === 'canceled') {
      // 서버 확정은 부르지 않음. 주문은 그대로 남아 "결제 이어하기"로 다시 시도
      onNotice({ kind: 'status', text: PG_CANCELED_MESSAGE });
      onRefresh(false);
    } else {
      onNotice({
        kind: 'alert',
        text:
          result.code === EMPTY_TOKEN_CODE
            ? PG_NO_TOKEN_MESSAGE
            : PG_FAILED_MESSAGE,
      });
      onRefresh(false);
    }
  };

  const run = async (kind: Running, task: () => Promise<void>) => {
    if (running) return;
    setRunning(kind);
    onNotice(null);
    try {
      await task();
    } catch (error) {
      const result = toPaymentActionError(error, true);
      onNotice({ kind: 'alert', text: result.message });
      if (result.refreshJob) onRefresh(result.refreshQuotes);
    } finally {
      setRunning(null);
    }
  };

  const createAndPay = () =>
    run('pay', async () => {
      if (!quote) return;
      await pay(await createQuoteOrder(quote.id));
    });

  const continuePayment = () =>
    run('continue', async () => {
      if (!pendingOrder) return;
      const order = await getPaymentOrder(pendingOrder.id);
      if (order.status === 'PAID') {
        onPaid();
      } else if (order.status === 'CREATED') {
        await pay(order);
      } else if (order.status === 'PENDING' || order.status === 'UNKNOWN') {
        settle(order);
      } else {
        onNotice({ kind: 'alert', text: STATE_CHANGED_MESSAGE });
        onRefresh(true);
      }
    });

  const checkResult = () =>
    run('check', async () => {
      if (!pendingOrder) return;
      const order = await getPaymentOrder(pendingOrder.id);
      if (order.status === 'PENDING' || order.status === 'UNKNOWN') {
        const confirmed = await confirmPaymentOrder(order.id);
        setActiveOrder(confirmed);
        settle(await getPaymentOrder(order.id));
      } else if (order.status === 'CREATED') {
        setConfirmationStarted(false);
        setActiveOrder(null);
        onNotice({
          kind: 'status',
          text: '결제가 시작되지 않았습니다. 다시 결제를 진행해 주세요.',
        });
        onRefresh(false);
      } else {
        settle(order);
      }
    });

  const busy = running !== null;
  const roomPath = generatePath(paths.C04, { roomId: job.roomId });
  const paymentNotice = notice && (
    <p className={`payment-notice payment-notice--${notice.kind}`} role={notice.kind === 'alert' ? 'alert' : 'status'}>
      {notice.text}
    </p>
  );

  if (needsAgreement && !canContinue && !canCheck && !mockOrder) {
    return (
      <section className="c06-card" aria-labelledby="c06-action-title">
        <h2 id="c06-action-title">결제</h2>
        {paymentNotice}
        <div className="c06-action">
          <p className="c06-note c06-agreement-required" role="status">
            아직 견적에 동의하지 않았습니다. 상담방으로 돌아가 견적 동의를
            진행해 주세요.
          </p>
          <button type="button" className="button c06-primary" disabled>
            결제하기
          </button>
        </div>
      </section>
    );
  }

  if (!canCreate && !canContinue && !canCheck && !mockOrder) {
    if (!quote && !pendingOrder && !notice) return null;
    if (job.displayStatus === '견적 만료') {
      return (
        <section className="c06-card" aria-labelledby="c06-action-title">
          <h2 id="c06-action-title">견적 만료</h2>
          {paymentNotice}
          <p className="c06-note" role="status">
            견적 유효기간이 만료되었습니다. 상담방으로 돌아가 운영자에게 새
            견적을 요청해 주세요.
          </p>
          <Link className="button c06-link" to={roomPath}>
            상담방으로 돌아가기
          </Link>
        </section>
      );
    }
    return (
      <section className="c06-card" aria-labelledby="c06-action-title">
        <h2 id="c06-action-title">진행 상태</h2>
        {paymentNotice}
        <p className="c06-note" role="status">
          현재 상태({job.displayStatus})에서는 결제를 진행할 수 없습니다.
        </p>
        <div className="c06-links">
          <Link className="button c06-link" to={paths.C11}>
            결제 및 환불 내역
          </Link>
          <Link className="button c06-link" to={roomPath}>
            상담방으로 돌아가기
          </Link>
        </div>
      </section>
    );
  }

  return (
    <section className="c06-card" aria-labelledby="c06-action-title">
      <h2 id="c06-action-title">결제</h2>
      {paymentNotice}
      {mockOrder && (
        <div className="c06-action">
          <PendingOrderSummary job={{ ...job, pendingOrder: mockOrder }} />
          <p className="c06-note">로컬 모의 결제 결과를 선택해 주세요.</p>
          <div className="c06-links">
            <button
              type="button"
              className="button"
              disabled={busy}
              onClick={() => {
                onNotice({
                  kind: 'alert',
                  text: '모의 결제에 실패했습니다. 결제를 다시 시도해 주세요.',
                });
                onRefresh(false);
              }}
            >
              모의 결제 실패
            </button>
            <SubmitButton
              type="button"
              className="button c06-primary"
              disabled={busy}
              pending={running === 'pay'}
              pendingText="결제 확인 중…"
              onClick={() =>
                void run('pay', async () => {
                  setConfirmationStarted(true);
                  const confirmed = await confirmPaymentOrder(
                    mockOrder.id,
                    mockPaymentToken(mockOrder),
                  );
                  setActiveOrder(confirmed);
                  settle(await getPaymentOrder(mockOrder.id));
                })
              }
            >
              모의 결제 성공
            </SubmitButton>
          </div>
        </div>
      )}

      {canCreate && (
        <div className="c06-action">
          <p className="c06-note">
            결제하기를 누르면 결제창으로 이동합니다.{' '}
            <strong>결제 유효 기한은 30분</strong>이며, 서버에서 결제가 확정되기
            전에는 완료 처리가 되지 않습니다.
          </p>
          <SubmitButton
            type="button"
            className="button c06-primary"
            pending={running === 'pay'}
            pendingText="결제 처리 중…"
            disabled={busy}
            onClick={() => void createAndPay()}
          >
            결제하기
          </SubmitButton>
        </div>
      )}

      {canContinue && (
        <div className="c06-action">
          <PendingOrderSummary job={{ ...job, pendingOrder }} />
          <SubmitButton
            type="button"
            className="button c06-primary"
            pending={running === 'continue'}
            pendingText="결제 처리 중…"
            disabled={busy}
            onClick={() => void continuePayment()}
          >
            결제 이어하기
          </SubmitButton>
        </div>
      )}

      {canCheck && (
        <div className="c06-action">
          <PendingOrderSummary job={{ ...job, pendingOrder }} />
          <p className="c06-note" role="status">
            {CHECKING_MESSAGE}
          </p>
          <SubmitButton
            type="button"
            className="button c06-accent"
            pending={running === 'check'}
            pendingText="결과 확인 중…"
            disabled={busy}
            onClick={() => void checkResult()}
          >
            결제 결과 확인
          </SubmitButton>
        </div>
      )}
    </section>
  );
}
