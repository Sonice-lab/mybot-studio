// 챗봇 관리 API 호출 모음 (화면마다 주소를 따로 쓰지 않게)
import { apiClient } from '../../shared/api/apiClient';
import { isIssued } from './chatbotFormat';
import type {
  BotSettingsRequest,
  BotView,
  InstallationView,
  JobSummary,
  OriginView,
  Page,
} from './types';

function botPath(botId: string): string {
  return `/bots/${encodeURIComponent(botId)}`;
}

export const chatbotApi = {
  // API-06-01 운영 중인 챗봇만 (토큰 충전처럼 쓸 수 있는 챗봇을 고르는 화면용)
  list: async (): Promise<Page<BotView>> => {
    const page = await apiClient.get<Page<BotView>>('/bots');
    return { ...page, items: page.items.filter(isIssued) };
  },

  // API-06-01 환불로 종료된 챗봇까지 (#359). 내 챗봇 화면(C01)에서 쓸 것
  listWithEnded: () => apiClient.get<Page<BotView>>('/bots'),

  // API-06-02
  get: (botId: string) => apiClient.get<BotView>(botPath(botId)),

  // API-06-07 켜기·끄기. 환불 진행 중에는 409
  setActive: (botId: string, active: boolean) =>
    apiClient.put<BotView>(`${botPath(botId)}/activation`, { active }),

  // API-06-08 표시 설정 수정. 보낸 항목만 바뀌고 응답은 바뀐 BotView.
  // 승인 전 챗봇은 409, 남의 챗봇은 404, 형식이 틀리면 400
  updateSettings: (botId: string, request: BotSettingsRequest) =>
    apiClient.patch<BotView>(`${botPath(botId)}/settings`, request),

  // API-06-03 공개 ID·설치 코드
  getInstallation: (botId: string) =>
    apiClient.get<InstallationView>(`${botPath(botId)}/installation`),

  // API-06-04
  listOrigins: (botId: string) =>
    apiClient.get<Page<OriginView>>(`${botPath(botId)}/origins`),

  // API-06-05. 형식이 틀리면 400 INVALID_ORIGIN
  addOrigin: (botId: string, origin: string) =>
    apiClient.post<OriginView>(`${botPath(botId)}/origins`, { origin }),

  // API-06-06 (204)
  deleteOrigin: (botId: string, originId: string) =>
    apiClient.delete<void>(
      `${botPath(botId)}/origins/${encodeURIComponent(originId)}`,
    ),

  // C01의 "진행 중인 제작 작업" 안내용. 응답은 최신순 한 페이지, 끝난 작업은 화면에서 걸러냄
  // shortcut: productionApi.listMine(#33)이 아직 dev에 없어 직접 호출함, #33 머지 때 그쪽으로 교체
  listJobs: () => apiClient.get<Page<JobSummary>>('/production-jobs'),
};
