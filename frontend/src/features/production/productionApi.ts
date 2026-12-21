import { apiClient } from '../../shared/api/apiClient';
import { ApiError } from '../../shared/api/ApiError';

export interface JobView {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  status: string;
  displayStatus: string;
  assignedAdminId: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface JobListOptions {
  status?: string;
  kind?: string;
  cursor?: string;
  limit?: number;
}

export interface JobPage {
  items: JobView[];
  nextCursor: string | null;
}

export const productionApi = {
  apply: () => apiClient.post<JobView>('/production-jobs', {}),

  // 조회 조건을 변경할 때는 이전 cursor를 전달하지 않는다.
  listMine: (options: JobListOptions = {}): Promise<JobPage> => {
    const query = new URLSearchParams();
    if (options.status) query.set('status', options.status);
    if (options.kind) query.set('kind', options.kind);
    if (options.cursor) query.set('cursor', options.cursor);
    if (options.limit !== undefined) query.set('limit', String(options.limit));
    const search = query.toString();
    return apiClient.get<JobPage>(
      search ? '/production-jobs?' + search : '/production-jobs',
    );
  },
};

const finishedStatuses = new Set(['COMPLETED', 'CANCELED', 'REFUNDED']);

export async function applyOrFindExistingJob(): Promise<JobView> {
  try {
    return await productionApi.apply();
  } catch (error) {
    if (
      !(error instanceof ApiError) ||
      error.status !== 409 ||
      error.code !== 'INITIAL_JOB_EXISTS'
    ) {
      throw error;
    }

    // 공용 ApiError에서 detail을 제공하지 않으므로 본인의 목록에서 기존 작업을 조회한다.
    let cursor: string | undefined;
    const visitedCursors = new Set<string>();
    for (;;) {
      const page = await productionApi.listMine({
        kind: 'INITIAL',
        cursor,
        limit: 100,
      });
      const job = page.items.find(
        (item) => item.kind === 'INITIAL' && !finishedStatuses.has(item.status),
      );
      if (job) return job;
      if (!page.nextCursor || visitedCursors.has(page.nextCursor)) throw error;
      cursor = page.nextCursor;
      visitedCursors.add(cursor);
    }
  }
}
