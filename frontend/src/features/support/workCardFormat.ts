import type { ChatMessage } from './supportApi';
import type { WorkCardJob, WorkEvent, WorkMessageDetails } from './workCardApi';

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
  JOB_IMPOSSIBLE: '제작 불가 판정',
  JOB_IMPOSSIBLE_WITHDRAWN: '제작 불가 판정 철회',
  QUOTE_REGISTERED: '견적 등록',
  QUOTE_AGREED: '견적 동의',
  QUOTE_EXPIRED: '견적 만료',
  PAYMENT_CONFIRMED: '결제 완료',
};

export function getWorkMessageAction(
  event: WorkEvent,
  events: WorkEvent[],
  job: WorkCardJob | null,
  details: WorkMessageDetails,
): { label: string; available: boolean } | undefined {
  const sameJob = events.filter((item) => item.jobId === event.jobId);
  const later = sameJob.filter((item) => {
    const order = compareWorkTime(item.createdAt, event.createdAt);
    return order > 0 || (order === 0 && BigInt(item.id) > BigInt(event.id));
  });
  const currentJob = job?.id === event.jobId ? job : null;
  const allowed = currentJob?.allowedActions ?? [];
  const quote =
    event.quoteId && details.quotes[event.quoteId]?.jobId === event.jobId
      ? details.quotes[event.quoteId]
      : undefined;
  const currentQuote = Boolean(
    event.quoteId && currentJob?.latestQuote?.id === event.quoteId,
  );
  const canceled = later.some((item) => item.type === 'JOB_CANCELED');
  if (
    event.type === 'SUBMISSION_REQUESTED' ||
    event.type === 'REVISION_REQUESTED'
  ) {
    const revision = event.type === 'REVISION_REQUESTED';
    const action = revision ? '자료 재제출하기' : '자료 제출하기';
    const nextRequest = later
      .filter(
        (item) =>
          item.type === 'REVISION_REQUESTED' ||
          item.type === 'SUBMISSION_REQUESTED',
      )
      .sort(
        (a, b) =>
          compareWorkTime(a.createdAt, b.createdAt) ||
          (BigInt(a.id) < BigInt(b.id) ? -1 : 1),
      )[0];
    const completed = later.some(
      (item) =>
        item.type === 'SUBMISSION_RECEIVED' &&
        (!nextRequest ||
          compareWorkTime(item.createdAt, nextRequest.createdAt) < 0 ||
          (compareWorkTime(item.createdAt, nextRequest.createdAt) === 0 &&
            BigInt(item.id) < BigInt(nextRequest.id))) &&
        (revision
          ? item.fromStatus === 'REVISION_REQUIRED'
          : item.fromStatus === 'SUBMISSION_REQUIRED'),
    );
    if (completed)
      return {
        label: revision ? '재제출 완료' : '제출 완료',
        available: false,
      };
    if (canceled || nextRequest || (job && !currentJob))
      return { label: '이전 요청', available: false };
    const correctSubmission =
      !revision ||
      Boolean(
        event.submissionId &&
        currentJob?.latestSubmission?.id === event.submissionId,
      );
    return {
      label: action,
      available:
        correctSubmission &&
        currentJob?.status ===
          (revision ? 'REVISION_REQUIRED' : 'SUBMISSION_REQUIRED') &&
        allowed.includes('SUBMIT_MATERIALS'),
    };
  }
  if (event.type === 'QUOTE_REGISTERED' || event.type === 'QUOTE_AGREED') {
    const label =
      event.type === 'QUOTE_REGISTERED' ? '견적 확인 및 동의' : '결제하기';
    if (!event.quoteId) return { label, available: false };
    const paid = sameJob.some(
      (item) =>
        item.type === 'PAYMENT_CONFIRMED' &&
        item.paymentId &&
        details.payments[item.paymentId]?.quoteId === event.quoteId,
    );
    const expired =
      quote?.status === 'EXPIRED' ||
      sameJob.some(
        (item) =>
          item.type === 'QUOTE_EXPIRED' && item.quoteId === event.quoteId,
      ) ||
      (currentQuote && currentJob?.displayStatus === '견적 만료');
    const agreed = Boolean(
      quote?.agreedAt ||
      sameJob.some(
        (item) =>
          item.type === 'QUOTE_AGREED' && item.quoteId === event.quoteId,
      ),
    );
    if (event.type === 'QUOTE_AGREED') {
      if (paid) return { label: '결제 완료', available: false };
      const matchingOrder = currentJob?.pendingOrder?.quoteId === event.quoteId;
      if (matchingOrder && allowed.includes('CHECK_PAYMENT_RESULT'))
        return { label: '결제 결과 확인', available: true };
      if (matchingOrder && allowed.includes('CONTINUE_PAYMENT'))
        return { label: '결제 이어하기', available: true };
    }
    if (expired) return { label: '기간 만료', available: false };
    if (canceled || quote?.status === 'INVALIDATED' || (job && !currentQuote))
      return { label: '이전 견적', available: false };
    if (event.type === 'QUOTE_REGISTERED') {
      if (agreed) return { label: '동의 완료', available: false };
      return {
        label,
        available: currentQuote && allowed.includes('AGREE_QUOTE'),
      };
    }
    return {
      label,
      available: currentQuote && allowed.includes('CREATE_PAYMENT_ORDER'),
    };
  }
}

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

export function workCardTitle(type: string): string {
  if (type === 'QUOTE_REGISTERED') return '제작 견적 안내';
  if (type === 'QUOTE_AGREED') return '결제 안내';
  return workEventLabel(type);
}

export function workStatusLabel(status: string | null): string | null {
  return status ? (statusLabels[status] ?? status) : null;
}
