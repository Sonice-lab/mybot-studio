// C06 견적 확인·동의·결제 API (API-03-03·03-13·03-14, API-04-01·04-04·04-05)
import { apiClient } from '../../shared/api/apiClient';
import {
  jobDetailApi,
  type OrderSummary,
  type QuoteView,
  type SubmissionView,
} from './jobDetailApi';

export interface PgCheckout {
  storeId: string;
  channelKey: string;
}

export interface OrderView {
  id: string;
  botId: string;
  quoteId: string | null;
  kind: string;
  amount: number;
  currency: string;
  pgPaymentId: string;
  status: string;
  expiresAt: string;
  tokenQuantity: number | null;
  paymentId: string | null;
  pgCheckout: PgCheckout | null;
  productionJobId?: string | null;
  customerId?: string | null;
  customerName?: string | null;
  verificationStatus?: string | null;
}

// 고객용 작업 상세 (원시 상태값은 받지 않음: 화면 판단은 displayStatus·allowedActions만)
export interface CustomerJobDetail {
  id: string;
  roomId: string;
  displayStatus: string;
  latestSubmission: SubmissionView | null;
  latestQuote: QuoteView | null;
  pendingOrder: OrderSummary | null;
  allowedActions: string[];
}

function orderPath(orderId: string): string {
  return `/payment-orders/${encodeURIComponent(orderId)}`;
}

// API-03-03
export const getCustomerJob = (jobId: string) =>
  apiClient.get<CustomerJobDetail>(
    `/production-jobs/${encodeURIComponent(jobId)}`,
  );

// API-03-13 (전체 이력을 한 번에 받음)
export const listJobQuotes = async (jobId: string): Promise<QuoteView[]> =>
  (await jobDetailApi.listQuotes(jobId)).items;

// API-03-14 (본문은 빈 객체)
export const agreeQuote = (quoteId: string) =>
  apiClient.post<QuoteView>(
    `/quotes/${encodeURIComponent(quoteId)}/agree`,
    {},
  );

// API-04-01 (금액·통화는 서버가 견적에서 결정)
export const createQuoteOrder = (quoteId: string) =>
  apiClient.post<OrderView>(
    `/quotes/${encodeURIComponent(quoteId)}/payment-orders`,
    {},
  );

// API-04-04
export const getPaymentOrder = (orderId: string) =>
  apiClient.get<OrderView>(orderPath(orderId));

// API-04-05: 결제 토큰이 있으면 승인 요청, 없으면 결과 확인(본문 {})
// 200(PAID)과 202(PENDING·UNKNOWN)는 응답 status로 구분
export const confirmPaymentOrder = (orderId: string, paymentToken?: string) =>
  apiClient.post<OrderView>(
    `${orderPath(orderId)}/confirm`,
    paymentToken === undefined ? {} : { paymentToken },
  );
