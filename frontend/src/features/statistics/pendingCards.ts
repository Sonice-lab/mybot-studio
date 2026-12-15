// O01 카드별 이름·개수·이동 주소
// 집계 기준·필터 값은 #32 댓글로 이수현 님과 합의 (12/14). 바뀌면 이 파일만 수정
// O02 복수 상태(status 반복)·O13 unassigned 필터는 목록 쪽 연결 전이라 아직 적용되지 않음
import { paths } from '../../app/router/paths';
import type { DashboardCard, PendingCard, PendingCounts } from './types';

interface CardInfo {
  label: string;
  count: (counts: PendingCounts) => number;
  listPath: string; // 카드 클릭 → 필터 걸린 목록
  isRefund: boolean;
}

// 상태가 여럿이면 status를 반복 (?status=A&status=B)
function jobList(...statuses: string[]): string {
  const params = new URLSearchParams();
  statuses.forEach((status) => params.append('status', status));
  return `${paths.O02}?${params.toString()}`;
}

export const PENDING_CARDS: Record<DashboardCard, CardInfo> = {
  NEW_APPLICATION: {
    label: '신규 신청',
    count: (c) => c.newApplication,
    listPath: jobList('CONSULTING'),
    isRefund: false,
  },
  MATERIAL_REVIEW: {
    label: '자료 검토',
    count: (c) => c.materialReview,
    listPath: jobList('REVIEWING'),
    isRefund: false,
  },
  GENERATION_FAILED: {
    label: '생성 실패',
    count: (c) => c.generationFailed,
    listPath: jobList('GENERATION_FAILED', 'TEST_FAILED'),
    isRefund: false,
  },
  INSPECTION: {
    label: '검수',
    count: (c) => c.inspection,
    listPath: jobList('INSPECTION'),
    isRefund: false,
  },
  REFUND_PENDING: {
    label: '환불 대기',
    count: (c) => c.refundPending,
    listPath: `${paths.O08}?status=REQUESTED`,
    isRefund: true,
  },
  UNASSIGNED_INQUIRY: {
    label: '미배정 문의',
    count: (c) => c.unassignedInquiry,
    listPath: `${paths.O13}?unassigned=true`,
    isRefund: false,
  },
};

// 화면에 보여 줄 카드 순서 (screens O01 + 미배정 문의, #32 댓글 합의)
export const CARD_ORDER: DashboardCard[] = [
  'NEW_APPLICATION',
  'MATERIAL_REVIEW',
  'GENERATION_FAILED',
  'INSPECTION',
  'REFUND_PENDING',
  'UNASSIGNED_INQUIRY',
];

// 최근 목록 한 줄 → 상세 화면 (O03 제작 / O09 환불)
export function detailPath(card: PendingCard, targetId: string): string {
  const id = encodeURIComponent(targetId);
  return PENDING_CARDS[card].isRefund
    ? paths.O09.replace(':refundId', id)
    : paths.O03.replace(':jobId', id);
}

const DATE_TIME = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'short',
});

// 서버는 UTC → 한국 시간으로 표시
export function formatDateTime(iso: string): string {
  return DATE_TIME.format(new Date(iso));
}
