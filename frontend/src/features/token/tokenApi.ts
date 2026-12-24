// 토큰 관련 API 호출 모음 (화면마다 주소를 따로 쓰지 않게)
import { apiClient } from '../../shared/api/apiClient';
import type { OrderView, TokenProductsView } from './orderTypes';
import type { LedgerPage, TokenUsageView, WalletView } from './types';

function botPath(botId: string): string {
  return `/bots/${encodeURIComponent(botId)}`;
}

export const tokenApi = {
  // API-06-09
  getWallet: (botId: string) =>
    apiClient.get<WalletView>(`${botPath(botId)}/wallet`),

  // API-06-10. cursor 없으면 첫 페이지 (최신순 30건)
  getLedger: (botId: string, cursor?: string | null) =>
    apiClient.get<LedgerPage>(
      `${botPath(botId)}/token-ledger` +
        (cursor ? `?cursor=${encodeURIComponent(cursor)}` : ''),
    ),

  // #71 일별 사용량 (오늘 포함 최근 days일, KST). 기본 30일
  getUsage: (botId: string, days = 30) =>
    apiClient.get<TokenUsageView>(`${botPath(botId)}/token-usage?days=${days}`),

  // API-04-02 충전 상품 (가격은 서버 설정값)
  getProducts: () => apiClient.get<TokenProductsView>('/token-products'),

  // API-04-03 충전 주문. 금액은 보내지 않음 (서버가 상품 코드로 정함)
  createOrder: (botId: string, productCode: string) =>
    apiClient.post<OrderView>(`${botPath(botId)}/token-orders`, {
      productCode,
    }),

  // API-04-05 결제 확정 (결제 모듈 API). 202면 아직 확인 중 → status로 판단
  // 결제 토큰이 없으면 새로 결제하지 않고 결과만 다시 확인 (본문 {})
  confirmOrder: (orderId: string, paymentToken?: string) =>
    apiClient.post<OrderView>(
      `/payment-orders/${encodeURIComponent(orderId)}/confirm`,
      paymentToken === undefined ? {} : { paymentToken },
    ),
};
