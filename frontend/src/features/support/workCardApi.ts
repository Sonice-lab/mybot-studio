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
