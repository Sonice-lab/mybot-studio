import type { ChatMessage } from './supportApi';
import type { WorkEvent } from './workCardApi';

type TimelineItem =
  { kind: 'message'; data: ChatMessage } | { kind: 'work'; data: WorkEvent };

export function compareWorkTime(first: string, second: string): number {
  const milliseconds = Date.parse(first) - Date.parse(second);
  if (milliseconds) return milliseconds;
  // API timestamps may include sub-millisecond precision.
  const fraction = (value: string) =>
    (value.match(/\.(\d+)(?:Z|[+-]\d{2}:\d{2})$/)?.[1] ?? '').padEnd(9, '0');
  return fraction(first).localeCompare(fraction(second));
}

export function mergeChatTimeline(
  messages: ChatMessage[],
  events: WorkEvent[],
): TimelineItem[] {
  const items: TimelineItem[] = [
    ...messages.map((data): TimelineItem => ({ kind: 'message', data })),
    ...events.map((data): TimelineItem => ({ kind: 'work', data })),
  ];
  return items.sort((a, b) => {
    const difference = compareWorkTime(a.data.createdAt, b.data.createdAt);
    if (difference) return difference;
    if (a.kind !== b.kind) return a.kind === 'message' ? -1 : 1;
    const first = BigInt(a.kind === 'message' ? a.data.seq : a.data.id);
    const second = BigInt(b.kind === 'message' ? b.data.seq : b.data.id);
    return first < second ? -1 : first > second ? 1 : 0;
  });
}

const eventLabels: Record<string, string> = {
  SUBMISSION_REQUESTED: '자료 제출 요청',
  SUBMISSION_RECEIVED: '자료 제출 완료',
  REVISION_REQUESTED: '자료 보완 요청',
  JOB_CANCELED: '제작 신청 취소',
  QUOTE_REGISTERED: '견적 등록',
};

const statusLabels: Record<string, string> = {
  CONSULTING: '상담 중',
  SUBMISSION_REQUIRED: '자료 제출 필요',
  REVIEWING: '자료 검토 중',
  REVISION_REQUIRED: '자료 보완 필요',
  QUOTED: '견적 확인 필요',
  QUOTE_EXPIRED: '견적 만료',
  PAID: '결제 완료',
  GENERATING: '생성 중',
  TESTING: '테스트 중',
  GENERATION_FAILED: '생성 실패',
  TEST_FAILED: '테스트 실패',
  INSPECTION: '검수 중',
  PAID_REVISION_REVIEW: '자료 검토 중',
  COMPLETED: '제작 완료',
  CANCELED: '신청 취소',
  IMPOSSIBLE: '제작 불가',
  REFUNDING: '환불 처리 중',
  REFUNDED: '환불 완료',
};

export function workEventLabel(type: string): string {
  return eventLabels[type] ?? type;
}

export function workStatusLabel(status: string | null): string | null {
  return status ? (statusLabels[status] ?? status) : null;
}
