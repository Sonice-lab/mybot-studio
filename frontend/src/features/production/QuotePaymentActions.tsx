import { useState } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { EMPTY_TOKEN_CODE, requestPgPayment } from '../payment/pgPayment';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { formatAmount, formatDateTime, orderStatusLabel } from './jobDetailFormat';
import {
  agreeQuote,
  confirmPaymentOrder,
  createQuoteOrder,
  getPaymentOrder,
  type CustomerJobDetail,
  type OrderView,
} from './productionPaymentApi';
import {
  AGREED_MESSAGE,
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

type Running = 'agree' | 'pay' | 'continue' | 'check';

interface QuotePaymentActionsProps {
  job: CustomerJobDetail;
  onNotice: (notice: PageNotice | null) => void;
  onRefresh: (withQuotes: boolean) => void;
  onPaid: () => void;
}

function PendingOrderSummary({ job }: { job: CustomerJobDetail }) {
  const order = job.pendingOrder;
  if (!order) return null;
  return (
    <dl className="c06-details">
      <dt>주문 번호</dt>
      <dd>#{order.id}</dd>
      <dt>주문 상태</dt>
      <dd>{orderStatusLabel(order.status)}</dd>
      <dt>결제 금액</dt>
      <dd>{formatAmount(order.amount, order.currency)}</dd>
      <dt>주문 만료일시</dt>
      <dd>{formatDateTime(order.expiresAt)}</dd>
    </dl>
  );
}

// 버튼은 서버가 준 allowedActions만 보고 보여 줌 (상태 문자열·pendingOrder 유무로 판단하지 않음)
export function QuotePaymentActions({
  job,
  onNotice,
  onRefresh,
  onPaid,
}: QuotePaymentActionsProps) {
  const [running, setRunning] = useState<Running | null>(null);
  const [checked, setChecked] = useState(false);

  const quote = job.latestQuote;
  const pendingOrder = job.pendingOrder;
  const canAgree =
    quote !== null && hasCustomerPaymentAction(job.allowedActions, 'AGREE_QUOTE');
  const canCreate =
    quote !== null &&
    hasCustomerPaymentAction(job.allowedActions, 'CREATE_PAYMENT_ORDER');
  const canContinue =
    pendingOrder !== null &&
    hasCustomerPaymentAction(job.allowedActions, 'CONTINUE_PAYMENT');
  const canCheck =
    pendingOrder !== null &&
    hasCustomerPaymentAction(job.allowedActions, 'CHECK_PAYMENT_RESULT');

  // 승인 결과: 200 + PAID 일 때만 성공. 그 외(202)는 미확정으로 안내하고 다시 조회
  const settle = (order: OrderView) => {
    if (order.status === 'PAID') {
      onPaid();
      return;
    }
    onNotice({ kind: 'status', text: UNCONFIRMED_MESSAGE });
    onRefresh(false);
  };

  const pay = async (order: OrderView) => {
    // 포트원 설정이 없는 로컬은 pgCheckout이 null → 모의 토큰으로 확정
    if (order.pgCheckout === null) {
      settle(await confirmPaymentOrder(order.id, mockPaymentToken(order)));
      return;
    }
    const result = await requestPgPayment({
      pgCheckout: order.pgCheckout,
      paymentId: order.pgPaymentId,
      orderName: '챗봇 제작',
      amount: order.amount,
    });
    if (result.kind === 'paid') {
      settle(await confirmPaymentOrder(order.id, result.paymentToken));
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
      const result = toPaymentActionError(error, kind !== 'agree');
      onNotice({ kind: 'alert', text: result.message });
      if (result.refreshJob) onRefresh(result.refreshQuotes);
    } finally {
      setRunning(null);
    }
  };

  const agree = () =>
    run('agree', async () => {
      if (!quote) return;
      await agreeQuote(quote.id);
      setChecked(false);
      onNotice({ kind: 'status', text: AGREED_MESSAGE });
      onRefresh(true);
    });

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
      settle(await confirmPaymentOrder(pendingOrder.id));
    });

  const busy = running !== null;
  const roomPath = generatePath(paths.C04, { roomId: job.roomId });

  if (!canAgree && !canCreate && !canContinue && !canCheck) {
    if (!quote && !pendingOrder) return null;
    if (job.displayStatus === '견적 만료') {
      return (
        <section className="c06-card" aria-labelledby="c06-action-title">
          <h2 id="c06-action-title">견적 만료</h2>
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
        <p className="c06-note" role="status">
          현재 상태({job.displayStatus})에서는 추가 견적 동의나 결제를 진행할 수
          없습니다.
        </p>
        <div className="c06-links">
          <Link className="button c06-link" to={roomPath}>
            상담방으로 돌아가기
          </Link>
          <Link className="button c06-link" to={paths.C11}>
            결제 및 환불 내역
          </Link>
        </div>
      </section>
    );
  }

  return (
    <section className="c06-card" aria-labelledby="c06-action-title">
      <h2 id="c06-action-title">견적 동의 및 결제</h2>

      {canAgree && (
        <div className="c06-action">
          <label className="c06-check">
            <input
              type="checkbox"
              checked={checked}
              disabled={busy}
              onChange={(event) => setChecked(event.target.checked)}
            />
            견적 금액과 산정 사유를 확인했으며 이에 동의합니다.
          </label>
          <SubmitButton
            type="button"
            className="button c06-primary"
            pending={running === 'agree'}
            pendingText="동의 처리 중…"
            disabled={!checked || busy}
            onClick={() => void agree()}
          >
            견적 동의하기
          </SubmitButton>
        </div>
      )}

      {canCreate && (
        <div className="c06-action">
          <p className="c06-note">
            결제하기를 누르면 결제 주문이 만들어지며 주문 유효시간은 30분입니다.
            서버에서 결제가 확정되기 전에는 완료 처리되지 않습니다. 결제 수단
            정보는 결제창에서 입력합니다.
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
          <PendingOrderSummary job={job} />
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
          <PendingOrderSummary job={job} />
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
