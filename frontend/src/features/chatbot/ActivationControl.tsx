// 챗봇 켜기·끄기 (C01 카드·C07 공통, API-06-07)
// 켜기는 바로, 끄기는 한 번 더 확인. 환불 진행 중이면 서버가 409 → 안내 문구 그대로 보여 줌
import { useState } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { chatbotApi } from './chatbotApi';
import { ConfirmAction } from './ConfirmAction';
import { isIssued } from './chatbotFormat';
import type { BotView } from './types';

interface ActivationControlProps {
  bot: BotView;
  onChanged: (bot: BotView) => void;
}

export function ActivationControl({ bot, onChanged }: ActivationControlProps) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // 승인 전·종료·환불 제한 중에는 바꿀 수 없음 (서버도 막지만 버튼을 아예 숨김)
  if (!isIssued(bot) || bot.refundBlocked) return null;

  const change = async (active: boolean) => {
    setPending(true);
    setError(null);
    try {
      onChanged(await chatbotApi.setActive(bot.id, active));
    } catch (e) {
      setError(
        e instanceof ApiError
          ? e.message
          : '상태를 바꾸지 못했습니다. 잠시 후 다시 시도해 주세요.',
      );
    } finally {
      setPending(false);
    }
  };

  return (
    <div className="bot-activation">
      {bot.manualActive ? (
        <ConfirmAction
          label="끄기"
          ariaLabel="챗봇 끄기"
          warning="끄면 방문자가 질문할 수 없습니다."
          confirmLabel="끄기 확인"
          pending={pending}
          onConfirm={() => void change(false)}
        />
      ) : (
        <SubmitButton
          type="button"
          pending={pending}
          className="button button--primary bot-button--accent"
          onClick={() => void change(true)}
        >
          켜기
        </SubmitButton>
      )}
      {error && (
        <p className="bot-error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
