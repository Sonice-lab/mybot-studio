// 원장 기록을 화면 문구로 바꿈
import type { LedgerView } from './types';

const LABELS: Record<string, string> = {
  BASIC_GRANT: '기본 지급',
  PURCHASE_GRANT: '충전',
  RESERVE: '답변 준비 (예약)',
  CONFIRM: '사용',
  RETURN: '반환',
  RECOVER: '회수',
  FORFEIT: '포기 (탈퇴)',
};

// "사용 가능" 기준 변화: 지급·충전·반환은 늘고, 예약은 줄고, 사용(확정)은 이미 예약 때 빠짐
const SIGNS: Record<string, string> = {
  BASIC_GRANT: '+',
  PURCHASE_GRANT: '+',
  RESERVE: '−',
  CONFIRM: '',
  RETURN: '+',
  RECOVER: '−',
  FORFEIT: '−',
};

export function ledgerLabel(type: string): string {
  return LABELS[type] ?? type; // 모르는 종류는 서버 값 그대로
}

export function ledgerQuantity(item: LedgerView): string {
  return `${SIGNS[item.type] ?? ''}${item.quantity.toLocaleString('ko-KR')}`;
}

const DATE_TIME = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'short',
  timeStyle: 'medium',
});

// 서버는 UTC → 한국 시간으로 표시
export function formatDateTime(iso: string): string {
  return DATE_TIME.format(new Date(iso));
}
