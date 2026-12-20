// C02 제작 신청 (F-APP-001, API-03-01·02)
// 화면 판단에는 status 대신 서버가 계산한 displayStatus만 사용
import { apiClient } from '../../shared/api/apiClient';
import { findActiveInitialJob } from './productionRequestFormat';

export interface InitialJobView {
  id: string;
  kind: string;
  botId: string;
  roomId: string;
  displayStatus: string;
  assignedAdminId: string | null;
  createdAt: string;
  updatedAt: string;
}

interface JobPage {
  items: InitialJobView[];
  nextCursor: string | null;
}

const PAGE_SIZE = 100;
const MAX_PAGES = 20;

// API-03-02: 최초 제작 작업 목록 (최신순). 모든 쪽을 이어서 가져옴
// 진행 중 작업을 찾았거나, nextCursor가 직전과 같거나, 쪽 수가 너무 많아지면 중단
export async function listInitialJobs(): Promise<InitialJobView[]> {
  const jobs: InitialJobView[] = [];
  let cursor: string | null = null;
  for (let page = 0; page < MAX_PAGES; page += 1) {
    const query: string = cursor
      ? `&cursor=${encodeURIComponent(cursor)}`
      : '';
    const result: JobPage = await apiClient.get<JobPage>(
      `/production-jobs?kind=INITIAL&limit=${PAGE_SIZE}${query}`,
    );
    jobs.push(...result.items);
    // 최신순이므로 진행 중 작업을 찾으면 더 읽지 않음
    if (findActiveInitialJob(result.items)) break;
    const next: string | null = result.nextCursor;
    if (!next || next === cursor) break;
    cursor = next;
  }
  return jobs;
}

// API-03-01: 최초 제작 신청 (본문 {}), 201이면 새 작업과 상담방 번호
export function applyProductionJob(): Promise<InitialJobView> {
  return apiClient.post<InitialJobView>('/production-jobs', {});
}
