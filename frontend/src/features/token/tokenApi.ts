// 토큰 관련 API 호출 모음 (화면마다 주소를 따로 쓰지 않게)
import { apiClient } from '../../shared/api/apiClient';
import type { LedgerPage, WalletView } from './types';

function botPath(botId: string): string {
  return `/bots/${encodeURIComponent(botId)}`;
}

export const tokenApi = {
  // API-06-09
  getWallet: (botId: string) =>
    apiClient.get<WalletView>(`${botPath(botId)}/wallet`),

  // API-06-10. cursor 없으면 첫 페이지 (최신순 30건)
  getLedger: (botId: string, cursor?: string | null) =>
    apiClient.get<LedgerPage>(
      `${botPath(botId)}/token-ledger` +
        (cursor ? `?cursor=${encodeURIComponent(cursor)}` : ''),
    ),
};
