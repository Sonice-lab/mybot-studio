// 운영자 대시보드 응답 모양 (API-09-06, 서버 statistics.dto와 같음)

export type PendingCard =
  | 'NEW_APPLICATION'
  | 'MATERIAL_REVIEW'
  | 'GENERATION_FAILED'
  | 'INSPECTION'
  | 'REFUND_PENDING';

export interface PendingCounts {
  newApplication: number;
  materialReview: number;
  generationFailed: number;
  inspection: number;
  refundPending: number;
}

// targetId는 문자열 (BIGINT 정밀도 보호), createdAt은 ISO-8601 UTC
export interface PendingWorkItem {
  card: PendingCard;
  targetId: string;
  status: string;
  createdAt: string;
}

export interface PendingDashboardView {
  counts: PendingCounts;
  workItems: PendingWorkItem[];
}
