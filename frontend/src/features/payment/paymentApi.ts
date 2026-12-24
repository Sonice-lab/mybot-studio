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
  // API-04-07 최신순. 첫 페이지는 cursor를 생략 (빈 문자열을 보내면 400)
  list: (cursor?: string | null) =>
    apiClient.get<PaymentPage>(
      cursor ? `/payments?cursor=${encodeURIComponent(cursor)}` : '/payments',
    ),
};
