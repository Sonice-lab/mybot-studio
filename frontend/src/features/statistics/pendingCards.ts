// O01 카드별 이름·개수·이동 주소
// 필터 값(?status=)은 이수현 님 확인 전 제안 값 (#32 댓글). 바뀌면 이 파일만 수정
import { paths } from '../../app/router/paths';
import type { PendingCard, PendingCounts } from './types';

interface CardInfo {
  label: string;
  count: (counts: PendingCounts) => number;
  listPath: string; // 카드 클릭 → 필터 걸린 목록
  isRefund: boolean;
}

const jobList = (statuses: string) =>
  `${paths.O02}?status=${encodeURIComponent(statuses)}`;

export const PENDING_CARDS: Record<PendingCard, CardInfo> = {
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
    listPath: jobList('GENERATION_FAILED,TEST_FAILED'),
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
};

// 화면에 보여 줄 카드 순서 (screens O01)
export const CARD_ORDER: PendingCard[] = [
  'NEW_APPLICATION',
  'MATERIAL_REVIEW',
  'GENERATION_FAILED',
  'INSPECTION',
  'REFUND_PENDING',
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
