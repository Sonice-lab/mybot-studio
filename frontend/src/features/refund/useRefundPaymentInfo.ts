import { useEffect, useState } from 'react';
import { paymentApi } from '../payment/paymentApi';
import { getPaymentOrder } from '../production/productionPaymentApi';
import { jobDetailApi } from '../production/jobDetailApi';
import type { RefundView } from './types';

interface PaymentInfo {
  pgPaymentId: string;
  siteName?: string;
}

async function loadPaymentInfo(paymentId: string, botId: string): Promise<PaymentInfo> {
  const payment = await paymentApi.get(paymentId);
  if (payment.id !== paymentId || payment.botId !== botId) {
    throw new Error('환불 대상 결제가 일치하지 않습니다.');
  }

  const order = await getPaymentOrder(payment.orderId);
  if (order.id !== payment.orderId || order.botId !== botId || order.paymentId !== paymentId) {
    throw new Error('환불 대상 주문이 일치하지 않습니다.');
  }

  const pgPaymentId = order.pgPaymentId;
  if (order.kind !== 'PRODUCTION' || !order.productionJobId) return { pgPaymentId };

  // 운영자 결제 상세와 동일하게 제작 작업의 최근 제출 자료를 참조한다.
  const job = await jobDetailApi.get(order.productionJobId).catch(() => null);
  const siteName = job?.id === order.productionJobId && job.botId === botId
    ? job.latestSubmission?.siteName?.trim()
    : undefined;
  return { pgPaymentId, siteName };
}

export function useRefundPaymentInfo(refund: RefundView | null) {
  // 환불 상태 폴링 중에는 결제 대상이 바뀔 때만 다시 조회한다.
  const botId = refund?.botId;
  const ids = [...new Set(refund?.items.map((item) => item.paymentId))].join(',');
  const [result, setResult] = useState<{
    botId: string;
    ids: string;
    payments: Map<string, PaymentInfo>;
    siteName?: string;
  }>();

  useEffect(() => {
    if (!botId || !ids) return;
    let cancelled = false;
    const paymentIds = ids.split(',');
    void Promise.allSettled(paymentIds.map((id) => loadPaymentInfo(id, botId))).then((rows) => {
      if (cancelled) return;
      const payments = new Map<string, PaymentInfo>();
      for (const [index, row] of rows.entries()) {
        if (row.status === 'fulfilled') payments.set(paymentIds[index], row.value);
      }
      // 토큰 주문에는 제작 작업 ID가 없어 같은 챗봇의 제작 결제에서 사이트명을 가져온다.
      const siteName = [...payments.values()].find((info) => info.siteName)?.siteName;
      setResult({ botId, ids, payments, siteName });
    });
    return () => {
      cancelled = true;
    };
  }, [botId, ids]);

  return result?.botId === botId && result?.ids === ids ? result : null;
}
