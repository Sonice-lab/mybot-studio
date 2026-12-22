// 회원 탈퇴 API 호출 (#70, API-02-08·09)
import { apiClient } from '../../shared/api/apiClient';
import type { WithdrawalEligibility } from './withdrawalTypes';

export const withdrawalApi = {
  // API-02-08. 고객만. 조회 시점 값이라 실제 탈퇴(API-02-09)에서 서버가 다시 확인함
  getEligibility: () =>
    apiClient.get<WithdrawalEligibility>('/me/withdrawal-eligibility'),

  // API-02-09. 완료 204. 막는 조건이 남으면 신청만 접수되고 409 WITHDRAWAL_BLOCKED
  withdraw: () =>
    apiClient.post<void>('/me/withdrawal', { agreeForfeit: true }),
};
