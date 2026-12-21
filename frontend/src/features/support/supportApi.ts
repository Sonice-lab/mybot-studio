import { apiClient } from '../../shared/api/apiClient';
import { ApiError } from '../../shared/api/ApiError';

export type RoomStatus = 'OPEN' | 'CLOSED';

export interface ChatMessage {
  id: string;
  seq: string;
  senderId: string;
  senderRole?: 'CLIENT' | 'ADMIN';
  text: string;
  createdAt: string;
  clientMessageId?: string;
}

export interface SupportRoom {
  id: string;
  status: RoomStatus;
  lastActivityAt: string;
  assignedAdmin: { id: string; name: string } | null;
  canSend: boolean;
  lastMessage: ChatMessage | null;
  activeJobId?: string | null;
  currentCard?: { jobId: string } | null;
}

export interface RoomPage {
  items: SupportRoom[];
  nextCursor: string | null;
  hasMore: boolean;
}

interface ProductionJob {
  roomId: string;
  status: string;
}

interface ProductionJobPage {
  items: ProductionJob[];
  nextCursor: string | null;
}

interface AdminProductionJobPage {
  items: (ProductionJob & { customerName: string | null })[];
  nextCursor: string | null;
}

export async function getProductionCustomerName(
  roomId: string,
): Promise<string | null> {
  const query = new URLSearchParams({ kind: 'INITIAL', limit: '100' });
  for (;;) {
    const page = await apiClient.get<AdminProductionJobPage>(
      `/production-jobs?${query}`,
    );
    const job = page.items.find((item) => item.roomId === roomId);
    if (job) return job.customerName;
    if (!page.nextCursor || page.nextCursor === query.get('cursor'))
      return null;
    query.set('cursor', page.nextCursor);
  }
}

const finishedProductionStatuses = new Set([
  'COMPLETED',
  'CANCELED',
  'REFUNDED',
]);

export async function startProductionConsultation(): Promise<string> {
  try {
    const job = await apiClient.post<ProductionJob>('/production-jobs', {});
    return job.roomId;
  } catch (error) {
    if (!(error instanceof ApiError) || error.code !== 'INITIAL_JOB_EXISTS') {
      throw error;
    }

    // The common ApiError has no conflict detail. Find the current initial
    // job through the authenticated customer's existing job list.
    const query = new URLSearchParams({ kind: 'INITIAL', limit: '100' });
    for (;;) {
      const page = await apiClient.get<ProductionJobPage>(
        `/production-jobs?${query}`,
      );
      const active = page.items.find(
        (job) => !finishedProductionStatuses.has(job.status),
      );
      if (active) return active.roomId;
      if (!page.nextCursor || page.nextCursor === query.get('cursor'))
        throw error;
      query.set('cursor', page.nextCursor);
    }
  }
}

export async function listRooms(options: {
  cursor?: string;
  status?: RoomStatus;
  limit?: number;
  unassigned?: boolean;
}): Promise<RoomPage> {
  const query = new URLSearchParams({ type: 'PRODUCTION' });
  if (options.status) query.set('status', options.status);
  if (options.cursor) query.set('cursor', options.cursor);
  if (options.limit) query.set('limit', String(options.limit));
  if (!options.unassigned)
    return apiClient.get<RoomPage>(`/support-rooms?${query}`);

  // The API filters by type and status. Follow its cursors to fill the filtered page.
  const limit = options.limit ?? 5;
  const items: SupportRoom[] = [];
  let nextCursor: string | null = null;
  for (;;) {
    query.set(
      'limit',
      String(items.length === limit ? 20 : limit - items.length),
    );
    const page = await apiClient.get<RoomPage>(`/support-rooms?${query}`);
    const unassigned = page.items.filter((room) => !room.assignedAdmin);
    if (items.length === limit && unassigned.length) {
      return { items, nextCursor, hasMore: true };
    }
    items.push(...unassigned);
    if (!page.hasMore || !page.nextCursor)
      return { items, nextCursor: null, hasMore: false };
    if (items.length === limit) nextCursor = page.nextCursor;
    query.set('cursor', page.nextCursor);
  }
}

export function getRoom(roomId: string) {
  return apiClient.get<SupportRoom>(`/support-rooms/${roomId}`);
}

export function getMessages(roomId: string, afterSeq: bigint) {
  return apiClient.get<{ messages: ChatMessage[]; hasMore: boolean }>(
    `/support-rooms/${roomId}/messages?afterSeq=${afterSeq}&limit=50`,
  );
}

const errorMessages: Record<string, string> = {
  ROOM_ASSIGNED_TO_OTHER: '다른 운영자가 담당 중인 문의 채팅방입니다.',
  RESOURCE_NOT_FOUND: '문의 채팅방을 찾을 수 없습니다.',
  FORBIDDEN: '이 문의 채팅방에 접근하거나 메시지를 전송할 권한이 없습니다.',
  RATE_LIMITED: '메시지 전송이 너무 잦습니다. 잠시 후 다시 시도해 주세요.',
  ROOM_CLOSED: '종료된 문의 채팅방입니다.',
};

export function chatError(code: string, message: string) {
  return errorMessages[code] ?? message;
}

export function roomError(error: unknown) {
  return error instanceof ApiError
    ? chatError(error.code, error.message)
    : '문의 정보를 불러오지 못했습니다. 다시 시도해 주세요.';
}

const dateFormat = new Intl.DateTimeFormat('sv-SE', {
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

export function formatActivity(date: string) {
  return dateFormat.format(new Date(date));
}
