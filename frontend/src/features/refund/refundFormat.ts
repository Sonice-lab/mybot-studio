// 환불 값을 화면 문구로 바꿈. 모르는 값은 서버 값 그대로 표시
import type { RefundAction } from './types';

export const STATUS_LABELS: Record<string, string> = {
  REQUESTED: '승인 대기',
  APPROVED: '승인됨 (실행 대기)',
  PROCESSING: '환불 진행 중',
  UNKNOWN: '결과 확인 중',
  PARTIAL: '일부 완료',
  FAILED: '환불 실패',
  COMPLETED: '환불 완료',
  REJECTED: '반려',
  CANCELED: '고객 취소',
  WITHDRAWN: '판정 철회',
};

export const KIND_LABELS: Record<string, string> = {
  INITIAL: '최초 제작',
  REPLACEMENT: 'PDF 교체',
  GENERAL_TOKEN: '일반 토큰',
  LATE_PAYMENT: '지연 결제',
};

const ITEM_STATUS_LABELS: Record<string, string> = {
  READY: '대기',
  PROCESSING: '진행 중',
  UNKNOWN: '확인 중',
  FAILED: '실패',
  SUCCEEDED: '성공',
};

export const statusLabel = (value: string) => STATUS_LABELS[value] ?? value;
export const kindLabel = (value: string) => KIND_LABELS[value] ?? value;
export const itemStatusLabel = (value: string) =>
  ITEM_STATUS_LABELS[value] ?? value;

// 화면이 아는 버튼만 (모르는 값은 무시 → 서버에 새 동작이 생겨도 화면이 깨지지 않음)
export function hasAction(
  actions: readonly string[],
  action: RefundAction,
): boolean {
  return actions.includes(action);
}

export function formatWon(amount: number): string {
  return `${amount.toLocaleString('ko-KR')}원`;
}

const DATE_TIME = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'medium',
});

// 서버는 UTC → 한국 시간으로 표시. 값이 없으면 "-"
export function formatDateTime(iso: string | null): string {
  return iso ? DATE_TIME.format(new Date(iso)) : '-';
}
