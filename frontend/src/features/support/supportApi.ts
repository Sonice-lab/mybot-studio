import { apiClient } from '../../shared/api/apiClient';
import { ApiError } from '../../shared/api/ApiError';
import { getWorkEvents } from './workCardApi';
import { compareWorkTime, workCardDescriptions, workCardTitle } from './workCardFormat';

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
  previewText?: string;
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
  const names = await getProductionCustomerNames([roomId]);
  return names.get(roomId) ?? null;
}

async function getProductionCustomerNames(
  roomIds: string[],
): Promise<Map<string, string | null>> {
  const remaining = new Set(roomIds);
  const names = new Map<string, string | null>();
  const query = new URLSearchParams({ kind: 'INITIAL', limit: '100' });
  while (remaining.size > 0) {
    const page = await apiClient.get<AdminProductionJobPage>(
      `/production-jobs?${query}`,
    );
    for (const job of page.items) {
      if (remaining.delete(job.roomId)) {
        names.set(job.roomId, job.customerName);
      }
    }
    if (!page.nextCursor || page.nextCursor === query.get('cursor'))
      break;
    query.set('cursor', page.nextCursor);
  }
  return names;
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
  operatorId?: string;
  customerPreview?: boolean;
}) {
  const query = new URLSearchParams({ type: 'PRODUCTION' });
  if (options.status) query.set('status', options.status);
  query.set('limit', '100');

  // 업무 카드 시각은 서버 문의 목록의 정렬에 포함되지 않으므로 전체 문의를 먼저 조회한다.
  const rooms = new Map<string, SupportRoom>();
  const seenCursors = new Set<string>();
  for (;;) {
    const page = await apiClient.get<RoomPage>(`/support-rooms?${query}`);
    for (const room of page.items) {
      if (!options.unassigned || !room.assignedAdmin) rooms.set(room.id, room);
    }
    if (!page.hasMore || !page.nextCursor) break;
    if (seenCursors.has(page.nextCursor)) {
      throw new Error('Room cursor did not advance');
    }
    seenCursors.add(page.nextCursor);
    query.set('cursor', page.nextCursor);
  }

  const items = [...rooms.values()];
  // 업무 카드 이력은 최신순이므로 첫 페이지의 첫 항목만 확인한다.
  for (let start = 0; start < items.length; start += 8) {
    const updated = await Promise.all(
      items.slice(start, start + 8).map(async (room) => {
        const page = await getWorkEvents(room.id);
        const event = page.items[0];
        if (
          !event ||
          (room.lastMessage &&
            compareWorkTime(event.createdAt, room.lastMessage.createdAt) < 0)
        ) {
          return room;
        }
        const description = options.customerPreview ? workCardDescriptions[event.type]?.text : undefined;
        return {
          ...room,
          previewText: `[${workCardTitle(event.type)}]${description ? ` ${description}` : ''}`,
          lastActivityAt:
            compareWorkTime(event.createdAt, room.lastActivityAt) > 0
              ? event.createdAt
              : room.lastActivityAt,
        };
      }),
    );
    items.splice(start, updated.length, ...updated);
  }

  items.sort((a, b) => {
    const time = compareWorkTime(b.lastActivityAt, a.lastActivityAt);
    if (time) return time;
    if (a.id === b.id) return 0;
    return BigInt(a.id) < BigInt(b.id) ? 1 : -1;
  });

  const limit = options.limit ?? 20;
  const offset = Number(/^activity:(\d+)$/.exec(options.cursor ?? '')?.[1] ?? 0);
  const end = offset + limit;
  const hasMore = end < items.length;
  const pageItems = items.slice(offset, end);
  if (options.operatorId) {
    const customerMessages = pageItems.filter((room) => {
      const message = room.lastMessage;
      return !room.previewText && message && (
        message.senderRole === 'CLIENT' ||
        (!message.senderRole &&
          message.senderId !== options.operatorId &&
          message.senderId !== room.assignedAdmin?.id)
      );
    });
    const names = await getProductionCustomerNames(
      customerMessages.map((room) => room.id),
    );
    for (const room of customerMessages) {
      const name = names.get(room.id);
      if (name && room.lastMessage) {
        room.previewText = `${name} : ${room.lastMessage.text}`;
      }
    }
  }
  return {
    items: pageItems,
    totalPages: Math.max(1, Math.ceil(items.length / limit)),
    nextCursor: hasMore ? `activity:${end}` : null,
    hasMore,
  };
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
