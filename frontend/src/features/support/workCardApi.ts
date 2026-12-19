import { apiClient } from '../../shared/api/apiClient';

export interface WorkEvent {
  id: string;
  jobId: string;
  type: string;
  fromStatus: string | null;
  toStatus: string | null;
  createdAt: string;
  actorId?: string;
  reason?: string;
  submissionId?: string;
  quoteId?: string;
  paymentId?: string;
}

export interface WorkEventPage {
  items: WorkEvent[];
  nextCursor: string | null;
}

interface JobReference {
  id: string;
  roomId: string;
}

interface JobPage {
  items: JobReference[];
  nextCursor: string | null;
}

export interface WorkCardJob extends JobReference {
  status: string;
  displayStatus: string;
  allowedActions: string[];
  latestSubmission?: { id: string; jobId: string; version: number } | null;
  latestQuote?: WorkQuote | null;
  pendingOrder?: WorkOrder | null;
  paymentSummary?: { id: string; orderId: string; status: string } | null;
}

export interface WorkQuote {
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

interface WorkOrder {
  id: string;
  quoteId: string | null;
  status: string;
  amount: number;
  currency: string;
  expiresAt: string;
}

interface WorkPayment {
  id: string;
  orderId: string;
  amount: number;
  currency: string;
  paidAt: string;
  status: string;
}

interface WorkSubmission {
  id: string;
  jobId: string;
  version: number;
  fileName: string;
}

export interface WorkMessageDetails {
  quotes: Record<string, WorkQuote>;
  payments: Record<string, WorkPayment & { quoteId: string | null }>;
  submissions: Record<string, WorkSubmission>;
  failed: boolean;
}

async function getHistorySubmissions(
  jobId: string,
  targetIds: Set<string>,
): Promise<WorkSubmission[]> {
  const found = new Map<string, WorkSubmission>();
  const cursors = new Set<string>();
  const query = new URLSearchParams({ limit: '100' });
  for (;;) {
    const page = await apiClient.get<{
      items: WorkSubmission[];
      nextCursor: string | null;
    }>(`/production-jobs/${jobId}/submissions?${query}`);
    for (const submission of page.items) {
      if (submission.jobId === jobId && targetIds.has(submission.id))
        found.set(submission.id, submission);
    }
    if (found.size === targetIds.size || !page.nextCursor)
      return [...found.values()];
    if (cursors.has(page.nextCursor))
      throw new Error('Submission cursor did not advance');
    cursors.add(page.nextCursor);
    query.set('cursor', page.nextCursor);
  }
}

export async function getWorkMessageDetails(
  events: WorkEvent[],
): Promise<WorkMessageDetails> {
  const quoteJobs = [
    ...new Set(
      events.filter((event) => event.quoteId).map((event) => event.jobId),
    ),
  ];
  const paymentIds = [
    ...new Set(
      events.flatMap((event) => (event.paymentId ? [event.paymentId] : [])),
    ),
  ];
  const submissionTargets = new Map<string, Set<string>>();
  for (const event of events) {
    if (event.type !== 'SUBMISSION_RECEIVED' || !event.submissionId) continue;
    const targets = submissionTargets.get(event.jobId) ?? new Set<string>();
    targets.add(event.submissionId);
    submissionTargets.set(event.jobId, targets);
  }
  const [quoteResults, paymentResults, submissionResults] = await Promise.all([
    Promise.allSettled(
      quoteJobs.map(async (jobId) => {
        const page = await apiClient.get<{ items: WorkQuote[] }>(
          `/production-jobs/${jobId}/quotes`,
        );
        return page.items.filter((quote) => quote.jobId === jobId);
      }),
    ),
    Promise.allSettled(
      paymentIds.map(async (paymentId) => {
        const payment = await apiClient.get<WorkPayment>(
          `/payments/${paymentId}`,
        );
        if (payment.id !== paymentId) throw new Error('Payment ID mismatch');
        const order = await apiClient.get<WorkOrder>(
          `/payment-orders/${payment.orderId}`,
        );
        if (order.id !== payment.orderId)
          throw new Error('Payment order ID mismatch');
        return { ...payment, quoteId: order.quoteId };
      }),
    ),
    Promise.allSettled(
      [...submissionTargets].map(([jobId, ids]) =>
        getHistorySubmissions(jobId, ids),
      ),
    ),
  ]);
  const quotes = Object.fromEntries(
    quoteResults.flatMap((result) =>
      result.status === 'fulfilled'
        ? result.value.map((quote) => [quote.id, quote])
        : [],
    ),
  );
  const payments = Object.fromEntries(
    paymentResults.flatMap((result) =>
      result.status === 'fulfilled' ? [[result.value.id, result.value]] : [],
    ),
  );
  return {
    quotes,
    payments,
    submissions: Object.fromEntries(
      submissionResults.flatMap((result) =>
        result.status === 'fulfilled'
          ? result.value.map((submission) => [submission.id, submission])
          : [],
      ),
    ),
    failed: [...quoteResults, ...paymentResults, ...submissionResults].some(
      (result) => result.status === 'rejected',
    ),
  };
}

export function getWorkEvents(roomId: string, cursor?: string) {
  const query = cursor ? `?cursor=${encodeURIComponent(cursor)}` : '';
  return apiClient.get<WorkEventPage>(
    `/support-rooms/${roomId}/work-events${query}`,
  );
}

export async function getAllWorkEvents(roomId: string): Promise<WorkEvent[]> {
  const events = new Map<string, WorkEvent>();
  const cursors = new Set<string>();
  let cursor: string | undefined;
  for (;;) {
    const page = await getWorkEvents(roomId, cursor);
    for (const event of page.items) events.set(event.id, event);
    if (!page.nextCursor) return [...events.values()];
    if (cursors.has(page.nextCursor))
      throw new Error('Work event cursor did not advance');
    cursors.add(page.nextCursor);
    cursor = page.nextCursor;
  }
}

async function findLatestRoomJob(roomId: string): Promise<string | null> {
  // RoomView currently omits activeJobId/currentCard. The authorized job
  // list is ordered by newest creation time and includes the room ID.
  const query = new URLSearchParams({ limit: '100' });
  for (;;) {
    const page = await apiClient.get<JobPage>(`/production-jobs?${query}`);
    const job = page.items.find((item) => item.roomId === roomId);
    if (job) return job.id;
    if (!page.nextCursor) return null;
    if (page.nextCursor === query.get('cursor')) {
      throw new Error('Production job cursor did not advance');
    }
    query.set('cursor', page.nextCursor);
  }
}

export async function getCurrentWorkCard(
  roomId: string,
  currentJobId?: string,
): Promise<WorkCardJob | null> {
  const jobId = currentJobId ?? (await findLatestRoomJob(roomId));
  if (!jobId) return null;
  const job = await apiClient.get<WorkCardJob>(`/production-jobs/${jobId}`);
  if (job.roomId !== roomId)
    throw new Error('Job does not belong to this room');
  return job;
}
