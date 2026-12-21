// O02 제작 작업 목록 API (API-03-02)
// 서버는 status를 한 번에 하나만 받음 → 복수 상태는 상태별로 따로 조회해 합침
// 목록 항목의 원시 status는 타입에 두지 않음 (화면은 displayStatus만 사용)
import { apiClient } from '../../shared/api/apiClient';

export interface AdminJobListItem {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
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
}

// 상태별 다음 커서. 상태 필터가 없으면 키 '' 하나만 씀
export type CursorMap = Record<string, string | null>;

export interface AdminJobListResult {
  items: AdminJobListItem[];
  cursors: CursorMap;
}

const NO_STATUS_KEY = '';

// 비어 있는 값은 아예 보내지 않음 (빈 cursor·kind는 서버가 400)
function buildQuery(query: AdminJobListQuery): string {
  const params = new URLSearchParams();
  if (query.status) params.set('status', query.status);
  if (query.kind) params.set('kind', query.kind);
  if (query.cursor) params.set('cursor', query.cursor);
  const text = params.toString();
  return text ? `?${text}` : '';
}

export const adminJobListApi = {
  list: (query: AdminJobListQuery) =>
    apiClient.get<AdminJobListPage>(`/production-jobs${buildQuery(query)}`),
};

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

// 첫 페이지: 상태가 0~1개면 요청 1번, 2개 이상이면 상태별로 병렬 요청
// 하나라도 실패하면 전체 실패 (부분 목록을 보여 주지 않음)
export async function listFirstPages(
  statuses: readonly string[],
  kind: string | null,
): Promise<AdminJobListResult> {
  const keys = statuses.length === 0 ? [NO_STATUS_KEY] : [...statuses];
  const pages = await Promise.all(
    keys.map((key) => adminJobListApi.list({ status: key, kind })),
  );
  const cursors: CursorMap = {};
  let items: AdminJobListItem[] = [];
  pages.forEach((page, index) => {
    cursors[keys[index]] = page.nextCursor;
    items = mergeJobItems(items, page.items);
  });
  return { items, cursors };
}

export function hasNextPage(cursors: CursorMap): boolean {
  return Object.values(cursors).some((cursor) => cursor !== null);
}

// 더 보기: 다음 커서가 남은 상태만 병렬 요청. 반환 items는 이번에 받은 것만
export async function listNextPages(
  kind: string | null,
  cursors: CursorMap,
): Promise<AdminJobListResult> {
  const pending = Object.entries(cursors).filter(
    (entry): entry is [string, string] => entry[1] !== null,
  );
  const pages = await Promise.all(
    pending.map(([key, cursor]) =>
      adminJobListApi.list({ status: key, kind, cursor }),
    ),
  );
  const nextCursors: CursorMap = { ...cursors };
  let items: AdminJobListItem[] = [];
  pages.forEach((page, index) => {
    nextCursors[pending[index][0]] = page.nextCursor;
    items = mergeJobItems(items, page.items);
  });
  return { items, cursors: nextCursors };
}
