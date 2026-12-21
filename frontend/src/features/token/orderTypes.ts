// C10 충전에서 쓰는 서버 응답 모양 (API-04-02 상품 목록, API-04-03·04-05 OrderView)
// ID는 BIGINT라 문자열로 옴
import type { PgCheckout } from '../production/productionPaymentApi';

export interface TokenProduct {
  code: string;
  quantity: number;
  amount: number;
  currency: string;
}

export interface TokenProductsView {
  products: TokenProduct[];
}

// 주문 상태: CREATED → PENDING(승인 요청 후) → PAID / FAILED / UNKNOWN / EXPIRED
export interface OrderView {
  id: string;
  botId: string;
  kind: string;
  amount: number;
  currency: string;
  pgPaymentId: string;
  status: string;
  expiresAt: string;
  tokenQuantity: number | null;
  paymentId: string | null;
  pgCheckout: PgCheckout | null; // 포트원 설정이 없으면 null (모의 결제)
}
