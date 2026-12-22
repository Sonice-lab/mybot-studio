// O02 제작 작업 목록 API (API-03-02)
// 서버는 status를 한 번에 하나만 받음 → 복수 상태는 상태별로 따로 조회해 합침
import { apiClient } from '../../shared/api/apiClient';
import { QUOTE_STATUS_FILTERS } from './adminJobListFormat';

export interface AdminJobListItem {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  status: string;
  displayStatus: string;
  assignedAdminId: string | null;
  createdAt: string;
  updatedAt: string;
  customerName: string | null;
  siteName: string | null;
}

export interface AdminJobListPage {
  items: AdminJobListItem[];
  nextCursor: string | null;
}

export interface AdminJobListQuery {
  status?: string | null;
  kind?: string | null;
  cursor?: string | null;
  limit?: number;
}

interface PageStream {
  status: string;
  cursor: string | null | undefined;
  buffered: AdminJobListItem[];
}

export interface AdminJobListResult {
  items: AdminJobListItem[];
  next: PageStream[] | null;
}

const NO_STATUS_KEY = '';
const PAGE_SIZE = 4;

// 비어 있는 값은 아예 보내지 않음 (빈 cursor·kind는 서버가 400)
function buildQuery(query: AdminJobListQuery): string {
  const params = new URLSearchParams();
  if (query.status) params.set('status', query.status);
  if (query.kind) params.set('kind', query.kind);
  if (query.cursor) params.set('cursor', query.cursor);
  params.set('limit', String(query.limit ?? PAGE_SIZE));
  const text = params.toString();
  return text ? `?${text}` : '';
}

export const adminJobListApi = {
  list: (query: AdminJobListQuery) =>
    apiClient.get<AdminJobListPage>(`/production-jobs${buildQuery(query)}`),
};

function serverStatuses(statuses: readonly string[]): string[] {
  if (statuses.length === 0) return [NO_STATUS_KEY];
  const quoteFilters = new Set<string>(QUOTE_STATUS_FILTERS);
  return [
    ...new Set(
      statuses.flatMap((status) =>
        quoteFilters.has(status) ? ['QUOTED', 'QUOTE_EXPIRED'] : [status],
      ),
    ),
  ];
}

async function listFilteredPage(
  query: AdminJobListQuery,
  statuses: readonly string[],
  ownerId?: string,
): Promise<AdminJobListPage> {
  const filterQuotePhase =
    (query.status === 'QUOTED' || query.status === 'QUOTE_EXPIRED') &&
    !QUOTE_STATUS_FILTERS.every((filter) => statuses.includes(filter));
  if (!filterQuotePhase && ownerId === undefined) {
    return adminJobListApi.list(query);
  }

  // QUOTED/QUOTE_EXPIRED의 실제 결제 단계는 서버 displayStatus로 구분한다.
  const displayStatuses = new Set<string>();
  if (statuses.includes('QUOTE_CONFIRMATION'))
    displayStatuses.add('견적 확인 필요');
  if (statuses.includes('PAYMENT_WAITING')) {
    displayStatuses.add('결제 대기');
    displayStatuses.add('결제 확인 중');
  }
  if (statuses.includes('QUOTE_EXPIRED')) displayStatuses.add('견적 만료');

  let cursor = query.cursor;
  const visitedCursors = new Set<string>();
  if (cursor) visitedCursors.add(cursor);
  for (;;) {
    const page = await adminJobListApi.list({ ...query, cursor });
    const items = page.items.filter(
      (item) =>
        (!filterQuotePhase || displayStatuses.has(item.displayStatus)) &&
        (ownerId === undefined || item.assignedAdminId === ownerId),
    );
    if (items.length > 0 || page.nextCursor === null) return { ...page, items };
    if (visitedCursors.has(page.nextCursor))
      throw new Error('제작 목록 커서가 갱신되지 않았습니다.');
    cursor = page.nextCursor;
    visitedCursors.add(cursor);
  }
}

// 서버 정렬(created_at DESC, id DESC)과 같게: 최신순, 같은 시각이면 번호 큰 순
function compareJobs(a: AdminJobListItem, b: AdminJobListItem): number {
  const timeDiff = Date.parse(b.createdAt) - Date.parse(a.createdAt);
  if (timeDiff !== 0) return timeDiff;
  const idA = BigInt(a.id);
  const idB = BigInt(b.id);
  if (idA === idB) return 0;
  return idA > idB ? -1 : 1;
}

// id 중복을 없애고 정렬해서 합침 (뒤에 온 값이 같은 id의 앞 값을 대체)
export function mergeJobItems(
  current: readonly AdminJobListItem[],
  incoming: readonly AdminJobListItem[],
): AdminJobListItem[] {
  const byId = new Map<string, AdminJobListItem>();
  for (const item of current) byId.set(item.id, item);
  for (const item of incoming) byId.set(item.id, item);
  return [...byId.values()].sort(compareJobs);
}

// 각 상태의 다음 후보를 확보한 뒤 전역 최신순으로 한 페이지를 구성한다.
export async function listFirstPages(
  statuses: readonly string[],
  kind: string | null,
  ownerId?: string,
): Promise<AdminJobListResult> {
  return listNextPages(
    kind,
    serverStatuses(statuses).map((status) => ({
      status,
      cursor: undefined,
      buffered: [],
    })),
    statuses,
    ownerId,
  );
}

export async function listNextPages(
  kind: string | null,
  streams: PageStream[],
  statuses: readonly string[],
  ownerId?: string,
): Promise<AdminJobListResult> {
  const filled = await Promise.all(
    streams.map(async (stream) => {
      let { cursor, buffered } = stream;
      const visited = new Set<string>();
      while (buffered.length < PAGE_SIZE + 1 && cursor !== null) {
        if (cursor !== undefined) {
          if (visited.has(cursor))
            throw new Error('제작 목록 커서가 갱신되지 않았습니다.');
          visited.add(cursor);
        }
        const page = await listFilteredPage(
          { status: stream.status, kind, cursor },
          statuses,
          ownerId,
        );
        buffered = mergeJobItems(buffered, page.items);
        cursor = page.nextCursor;
      }
      return { ...stream, cursor, buffered };
    }),
  );
  const items = filled
    .reduce<AdminJobListItem[]>(
      (all, stream) => mergeJobItems(all, stream.buffered),
      [],
    )
    .slice(0, PAGE_SIZE);
  const selectedIds = new Set(items.map((item) => item.id));
  const next = filled
    .map((stream) => ({
      ...stream,
      buffered: stream.buffered.filter((item) => !selectedIds.has(item.id)),
    }))
    .filter((stream) => stream.buffered.length > 0 || stream.cursor !== null);
  return { items, next: next.length > 0 ? next : null };
}
