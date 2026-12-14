// 운영자 대시보드 API 호출
import { apiClient } from '../../shared/api/apiClient';
import type { PendingDashboardView } from './types';

export const dashboardApi = {
  // API-09-06 (운영자만, 고객 403)
  getPending: () =>
    apiClient.get<PendingDashboardView>('/admin/dashboard/pending'),
};
