// 토큰 잔액 한 줄 (C01 카드·C07 공통, API-06-09). 잔액을 못 불러와도 화면 나머지는 그대로
import { useCallback } from 'react';
import { useLoad } from '../../shared/hooks/useLoad';
import { tokenApi } from '../token/tokenApi';
import { formatCount } from './chatbotFormat';

export function WalletSummary({ botId }: { botId: string }) {
  const load = useCallback(() => tokenApi.getWallet(botId), [botId]);
  const { state, reload } = useLoad(load, '잔액을 불러오지 못했습니다.');

  if (state.status === 'loading') return <span>불러오는 중…</span>;
  if (state.status === 'error') {
    return (
      <span>
        확인하지 못했습니다{' '}
        <button type="button" className="bot-link-button" onClick={reload}>
          다시 시도
        </button>
      </span>
    );
  }
  const { available, reserved } = state.data;
  return (
    <span>
      <strong>{formatCount(available)}</strong>
      {reserved > 0 && ` (답변 준비 중 ${formatCount(reserved)} 별도)`}
    </span>
  );
}
