// 환불 API 호출 모음 (#31, API-07-01·02·03·04·05·06, #69 API-07-08)
import { apiClient } from '../../shared/api/apiClient';
import type {
  RefundItemView,
  RefundPage,
  RefundTargetPayment,
  RefundView,
} from './types';

export interface RefundListQuery {
  status?: string | null;
  kind?: string | null;
  cursor?: string | null;
}

function refundPath(refundId: string): string {
  return `/refund-requests/${encodeURIComponent(refundId)}`;
}

export const refundApi = {
  // API-07-01. 고객 환불 신청 (사유 필수, 최대 1000자). 유형·금액은 서버가 정함
  apply: (paymentId: string, reason: string) =>
    apiClient.post<RefundView>(
      `/payments/${encodeURIComponent(paymentId)}/refund-requests`,
      { reason },
    ),
  // #39 결제 상세: 신청 폼이 환불 유형·신청 가능 여부를 먼저 보여 주기 위해
  getPayment: (paymentId: string) =>
    apiClient.get<RefundTargetPayment>(
      `/payments/${encodeURIComponent(paymentId)}`,
    ),
  // API-07-02. 운영자 목록, 최신순 30건 (조건이 바뀌면 cursor 없이 첫 페이지부터)
  list: ({ status, kind, cursor }: RefundListQuery = {}) => {
    const params = new URLSearchParams();
    if (status) params.set('status', status);
    if (kind) params.set('kind', kind);
    if (cursor) params.set('cursor', cursor);
    const query = params.toString();
    return apiClient.get<RefundPage>(
      `/refund-requests${query ? `?${query}` : ''}`,
    );
  },

  // API-07-03
  get: (refundId: string) => apiClient.get<RefundView>(refundPath(refundId)),

  // API-07-04. 고객만, 승인 전까지 (요청 본문 없음)
  cancel: (refundId: string) =>
    apiClient.post<RefundView>(`${refundPath(refundId)}/cancel`),

  // API-07-05. 202: 승인만 기록, 환불 실행은 별도
  approve: (refundId: string) =>
    apiClient.post<RefundView>(`${refundPath(refundId)}/approve`),

  // API-07-06. 사유 필수 (최대 1000자)
  reject: (refundId: string, reason: string) =>
    apiClient.post<RefundView>(`${refundPath(refundId)}/reject`, { reason }),

  // API-07-08. 확정 실패 항목만 다시 PG 환불 (운영자). PG 결과까지 반영한 항목을 돌려줌
  retryItem: (itemId: string) =>
    apiClient.post<RefundItemView>(
      `/refund-items/${encodeURIComponent(itemId)}/retry`,
    ),
};
