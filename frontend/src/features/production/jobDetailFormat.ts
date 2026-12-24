// O03 제작 작업 상세에서 값을 화면 문구로 바꿈. 모르는 값은 서버 값 그대로 표시
import type { SubmissionQuestion } from './jobDetailApi';

export const TAB_KEYS = [
  'materials',
  'quote',
  'payment',
  'generation',
  'inspection',
  'history',
] as const;

export type TabKey = (typeof TAB_KEYS)[number];

export const TAB_LABELS: Record<TabKey, string> = {
  materials: '자료',
  quote: '견적',
  payment: '결제',
  generation: '생성',
  inspection: '검수',
  history: '이력',
};

// 값이 없거나 잘못되면 자료 탭
export function parseTab(value: string | null): TabKey {
  return TAB_KEYS.find((key) => key === value) ?? 'materials';
}

const KIND_LABELS: Record<string, string> = {
  INITIAL: '최초 제작',
  REPLACEMENT: 'PDF 교체',
};

const QUOTE_STATUS_LABELS: Record<string, string> = {
  OFFERED: '동의 대기',
  AGREED: '동의 완료',
  EXPIRED: '만료',
  INVALIDATED: '무효',
  PAID: '결제 완료',
};

const ORDER_STATUS_LABELS: Record<string, string> = {
  CREATED: '주문 생성',
  PENDING: '결제 진행 중',
  UNKNOWN: '결과 확인 중',
  PAID: '결제 완료',
  FAILED: '결제 실패',
  CANCELED: '취소',
  EXPIRED: '만료',
};

const PAYMENT_STATUS_LABELS: Record<string, string> = {
  PAID: '결제 완료',
  PENDING: '결제 진행 중',
  UNKNOWN: '결과 확인 중',
  FAILED: '결제 실패',
  CANCELED: '취소',
  REFUNDED: '환불 완료',
  PARTIALLY_REFUNDED: '일부 환불',
};

export const kindLabel = (value: string) => KIND_LABELS[value] ?? value;
export const quoteStatusLabel = (value: string) =>
  QUOTE_STATUS_LABELS[value] ?? value;
export const orderStatusLabel = (value: string) =>
  ORDER_STATUS_LABELS[value] ?? value;
export const paymentStatusLabel = (value: string) =>
  PAYMENT_STATUS_LABELS[value] ?? value;

export function formatAmount(amount: number, currency: string): string {
  const value = amount.toLocaleString('ko-KR');
  return currency === 'KRW' ? `${value}원` : `${value} ${currency}`;
}

const DATE_TIME = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
});

// 서버는 UTC → 한국 시간으로 표시. 값이 없으면 "-"
export function formatDateTime(iso: string | null | undefined): string {
  return iso ? DATE_TIME.format(new Date(iso)) : '-';
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes}B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)}KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)}MB`;
}

export function textOrDash(value: string | null | undefined): string {
  return value ? value : '-';
}

// 담당 운영자 표시: 미배정 / 본인 / 타 운영자
export function assigneeText(
  assignedAdminId: string | null,
  meId: string | undefined,
): string {
  if (assignedAdminId === null) return '미배정';
  if (assignedAdminId === meId) return `본인 (#${assignedAdminId})`;
  return `타 운영자 담당 (#${assignedAdminId})`;
}

export function isOtherAdmin(
  assignedAdminId: string | null,
  meId: string | undefined,
): boolean {
  return assignedAdminId !== null && assignedAdminId !== meId;
}

export function hasAction(
  actions: readonly string[],
  action:
    | 'REQUEST_SUBMISSION'
    | 'REQUEST_REVISION'
    | 'REGISTER_QUOTE'
    | 'MARK_IMPOSSIBLE'
    | 'WITHDRAW_IMPOSSIBLE',
): boolean {
  return actions.includes(action);
}

// 견적 등록 불가 안내: REQUEST_REVISION은 있고 REGISTER_QUOTE는 없을 때만
export function showQuoteBlockedNotice(actions: readonly string[]): boolean {
  return (
    hasAction(actions, 'REQUEST_REVISION') &&
    !hasAction(actions, 'REGISTER_QUOTE')
  );
}

// 견적 등록 조건 (O05 질문 설정 규칙과 같음)
export const CUSTOMER_MIN = 5;
export const OUTSIDE_EXACT = 2;

export interface QuestionSummary {
  customerCount: number;
  customerWithPages: number;
  outsideCount: number;
  outsideWithPages: number;
}

export function summarizeQuestions(
  questions: readonly SubmissionQuestion[],
): QuestionSummary {
  const active = questions.filter((question) => question.enabled);
  const customer = active.filter((question) => question.kind === 'CUSTOMER');
  const outside = active.filter((question) => question.kind === 'OUTSIDE');
  const hasPages = (question: SubmissionQuestion) =>
    question.expectedPages !== null && question.expectedPages.length > 0;
  return {
    customerCount: customer.length,
    customerWithPages: customer.filter(hasPages).length,
    outsideCount: outside.length,
    outsideWithPages: outside.filter(hasPages).length,
  };
}

export function questionKindLabel(kind: string): string {
  if (kind === 'CUSTOMER') return '고객 질문';
  if (kind === 'OUTSIDE') return '범위 밖 질문';
  return kind;
}
