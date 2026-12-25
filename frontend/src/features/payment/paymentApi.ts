// 결제 내역 API 호출 모음 (C11)
import { apiClient } from '../../shared/api/apiClient';

// API-04-07 결제 목록 항목 (백엔드 PaymentView). ID는 문자열, 금액은 원화 정수
export interface PaymentView {
  id: string;
  orderId: string;
  botId: string;
  kind: string; // PRODUCTION | TOKEN
  productName: string;
  amount: number;
  currency: string;
  paidAt: string;
  status: string; // PAID | PARTIALLY_REFUNDED | REFUNDED
  refundedAmount: number;
  refundEligible: boolean;
  refundIneligibleReason: string | null;
  productionJobId?: string | null;
  refundRequestId: string | null; // 가장 최근 환불 요청 (환불 상세 링크용, 취소·철회 제외)
}

export interface PaymentPage {
  items: PaymentView[];
  nextCursor: string | null;
}

export const paymentApi = {
  list: (cursor?: string | null) => {
    const params = new URLSearchParams({ limit: '30' });
    if (cursor) params.set('cursor', cursor);
    return apiClient.get<PaymentPage>(`/payments?${params}`);
  },
  get: (paymentId: string) =>
    apiClient.get<PaymentView>(`/payments/${encodeURIComponent(paymentId)}`),
};
