// 알림 API 호출 모음 (API-09-01 ~ 09-03)
// GET은 서버 상태를 바꾸지 않음. 확인 처리는 acknowledge(화면에 실제 표시된 ID)로만 (BR-NOT-01)
import { apiClient } from '../../shared/api/apiClient';
import type { NotificationListView, UnreadCountView } from './types';

// 서버 제한: 확인 처리 요청은 한 번에 최대 100개 (AcknowledgeRequest)
export const ACKNOWLEDGE_MAX_IDS = 100;

export const notificationApi = {
  // API-09-01. cursor 없으면 첫 페이지 (최신순)
  getList: (cursor?: string | null, limit?: number) => {
    const params = new URLSearchParams();
    if (cursor) params.set('cursor', cursor);
    if (limit !== undefined) params.set('limit', String(limit));
    const query = params.toString();
    return apiClient.get<NotificationListView>(
      `/notifications${query ? `?${query}` : ''}`,
    );
  },

  // API-09-02 (30초 폴링). 확인 처리하지 않음
  getUnreadCount: () =>
    apiClient.get<UnreadCountView>('/notifications/unread-count'),

  // API-09-03. 성공 시 204 (본문 없음). 남의 ID는 서버가 무시함
  acknowledge: (ids: string[]) =>
    apiClient.post<void>('/notifications/acknowledge', { ids }),
};
