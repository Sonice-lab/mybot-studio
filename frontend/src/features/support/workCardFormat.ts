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

export const workCardDescriptions: Record<string, { text: string; operatorText?: string }> = {
  SUBMISSION_REQUESTED: {
    text: '제작에 필요한 자료를 제출해 주세요.',
    operatorText: '고객에게 제작 자료 제출을 요청했습니다.',
  },
  SUBMISSION_RECEIVED: {
    text: '제출한 자료를 검토 중입니다.',
  },
  REVISION_REQUESTED: {
    text: '제출 자료를 보완한 뒤 다시 제출해 주세요.',
    operatorText: '고객에게 제출 자료의 보완을 요청했습니다.',
  },
  JOB_CANCELED: {
    text: '제작 신청이 취소되었습니다. 기존 상담방에서 계속 문의할 수 있습니다.',
    operatorText: '고객이 제작 신청을 취소했습니다. 제작 절차가 종료되었습니다.',
  },
  QUOTE_REGISTERED: {
    text: '제작 견적이 등록되었습니다.',
    operatorText: '고객에게 제작 견적을 안내했습니다.',
  },
  QUOTE_AGREED: {
    text: '견적에 동의했습니다. 결제를 진행해 주세요.',
    operatorText: '고객이 결제를 진행 중입니다.',
  },
  QUOTE_EXPIRED: {
    text: '견적 유효기간이 만료되었습니다.',
  },
  PAYMENT_CONFIRMED: {
    text: '결제가 완료되었습니다. 챗봇 제작이 진행됩니다.',
  },
};

export function hasUnconfirmedPayment(job: WorkCardJob | null, quoteId?: string): boolean {
  const order = job?.pendingOrder;
  return Boolean(
    order &&
      (quoteId === undefined || order.quoteId === quoteId) &&
      (order.status === 'PENDING' || order.status === 'UNKNOWN'),
  );
}

export function getWorkMessageAction(
  event: WorkEvent,
  events: WorkEvent[],
  job: WorkCardJob | null,
  details: WorkMessageDetails,
  now = Date.now(),
): { label: string; available: boolean } | undefined {
  const sameJob = events.filter((item) => item.jobId === event.jobId);
  const later = sameJob.filter((item) => {
    const order = compareWorkTime(item.createdAt, event.createdAt);
    return order > 0 || (order === 0 && BigInt(item.id) > BigInt(event.id));
  });
  const currentJob = job?.id === event.jobId ? job : null;
  const allowed = currentJob?.allowedActions ?? [];
  const quote =
    currentJob?.latestQuote && currentJob.latestQuote.id === event.quoteId
      ? currentJob.latestQuote
      : event.quoteId && details.quotes[event.quoteId]?.jobId === event.jobId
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
      Boolean(quote && ['OFFERED', 'AGREED'].includes(quote.status) && Date.parse(quote.expiresAt) <= now) ||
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
    if (hasUnconfirmedPayment(currentJob, event.quoteId)) {
      const canCheck = event.type === 'QUOTE_AGREED' && allowed.includes('CHECK_PAYMENT_RESULT');
      return {
        label: canCheck ? '결제 결과 확인' : '결제 확인 중',
        available: canCheck,
      };
    }
    if (event.type === 'QUOTE_AGREED') {
      if (paid) return { label: '결제 완료', available: false };
      const matchingOrder = currentJob?.pendingOrder?.quoteId === event.quoteId;
      if (matchingOrder && allowed.includes('CHECK_PAYMENT_RESULT'))
        return { label: '결제 결과 확인', available: true };
      if (matchingOrder && currentJob?.pendingOrder && Date.parse(currentJob.pendingOrder.expiresAt) > now && allowed.includes('CONTINUE_PAYMENT'))
        return { label: '결제 이어하기', available: true };
    }
    if (canceled || quote?.status === 'INVALIDATED' || (job && !currentQuote))
      return { label: expired && quote?.status !== 'INVALIDATED' ? '기간 만료' : '이전 견적', available: false };
    if (expired) return { label: '기간 만료', available: false };
    if (event.type === 'QUOTE_REGISTERED') {
      if (agreed) return { label: '동의 완료', available: false };
      return {
        label,
        available: Boolean(quote) && currentQuote && allowed.includes('AGREE_QUOTE'),
      };
    }
    return {
      label,
      available: Boolean(quote?.agreedAt) && currentQuote && allowed.includes('CREATE_PAYMENT_ORDER'),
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
