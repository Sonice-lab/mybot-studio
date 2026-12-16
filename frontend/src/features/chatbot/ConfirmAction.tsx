// 되돌리기 번거로운 동작(끄기·삭제)은 한 번 더 확인 (브라우저 팝업 대신 그 자리에서)
// 첫 클릭 → 안내 문구와 [확인][취소], 확인을 누르면 onConfirm 실행
import { useState } from 'react';
import { SubmitButton } from '../../shared/ui/SubmitButton';

interface ConfirmActionProps {
  label: string; // 처음 보이는 버튼 글자
  ariaLabel?: string; // 같은 글자 버튼이 여러 개일 때 구분용
  warning: string; // 확인 단계의 안내 문구
  confirmLabel: string;
  pending: boolean;
  onConfirm: () => void;
}

export function ConfirmAction({
  label,
  ariaLabel,
  warning,
  confirmLabel,
  pending,
  onConfirm,
}: ConfirmActionProps) {
  const [asking, setAsking] = useState(false);

  if (!asking) {
    return (
      <button
        type="button"
        className="button"
        aria-label={ariaLabel}
        onClick={() => setAsking(true)}
      >
        {label}
      </button>
    );
  }
  return (
    <span className="bot-confirm" role="group" aria-label={ariaLabel ?? label}>
      <span className="bot-confirm__text">{warning}</span>
      <SubmitButton
        type="button"
        pending={pending}
        className="button bot-button--danger"
        onClick={onConfirm}
      >
        {confirmLabel}
      </SubmitButton>
      <button
        type="button"
        className="button"
        disabled={pending}
        onClick={() => setAsking(false)}
      >
        취소
      </button>
    </span>
  );
}
