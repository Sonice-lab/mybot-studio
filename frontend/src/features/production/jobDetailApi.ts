// O03 제작 작업 상세 API (API-03-03·04·06·09·13)
import { apiClient } from '../../shared/api/apiClient';
import type { SubmissionView } from './submissionApi';

export type { SubmissionView, SubmissionQuestion } from './submissionApi';

export interface QuoteView {
  id: string;
  jobId: string;
  submissionId: string;
  amount: number;
  currency: string;
  reason: string;
  status: string;
  expiresAt: string;
  agreedAt: string | null;
}

export interface OrderSummary {
  id: string;
  quoteId: string | null;
  status: string;
  amount: number;
  currency: string;
  expiresAt: string;
}

export interface PaymentSummary {
  id: string;
  orderId: string;
  status: string;
  amount: number;
  currency: string;
  paidAt: string | null;
}

export interface AdminJobDetail {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  status: string; // 참고용. 화면 판단에는 쓰지 않음
  displayStatus: string;
  assignedAdminId: string | null;
  createdAt: string;
  updatedAt: string;
  latestSubmission: SubmissionView | null;
  latestQuote: QuoteView | null;
  pendingOrder: OrderSummary | null;
  paymentSummary: PaymentSummary | null;
  allowedActions: string[];
}

export interface CursorPage<T> {
  items: T[];
  nextCursor: string | null;
}

function jobPath(jobId: string): string {
  return `/production-jobs/${encodeURIComponent(jobId)}`;
}

export const jobDetailApi = {
  // API-03-03
  get: (jobId: string) => apiClient.get<AdminJobDetail>(jobPath(jobId)),

  // API-03-04 (응답은 요약뿐이라 성공 후 get으로 다시 조회)
  requestSubmission: (jobId: string) =>
    apiClient.post<unknown>(`${jobPath(jobId)}/submission-request`, {}),

  // API-03-09
  requestRevision: (jobId: string, reason: string) =>
    apiClient.post<unknown>(`${jobPath(jobId)}/revision-request`, { reason }),

  // API-05-09 제작 불가 판정 (#80): 작업 IMPOSSIBLE + 환불 요청 자동 등록, 성공 후 get으로 다시 조회
  markImpossible: (jobId: string, reason: string) =>
    apiClient.post<unknown>(`${jobPath(jobId)}/impossible`, { reason }),

  // API-05-10 제작 불가 판정 철회 (#80): 환불(PG) 시작 전에만 가능
  withdrawImpossible: (jobId: string, reason: string) =>
    apiClient.post<unknown>(`${jobPath(jobId)}/impossible-withdrawal`, { reason }),

  // API-03-11
  cancel: (jobId: string, reason: string) =>
    apiClient.post<unknown>(`${jobPath(jobId)}/cancel`, { reason: reason || null }),

  // API-03-06 제출 이력 (첫 페이지)
  listSubmissions: (jobId: string) =>
    apiClient.get<CursorPage<SubmissionView>>(`${jobPath(jobId)}/submissions`),

  // API-03-13 견적 이력
  listQuotes: (jobId: string) =>
    apiClient.get<CursorPage<QuoteView>>(`${jobPath(jobId)}/quotes`),
};
