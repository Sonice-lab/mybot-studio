// 되돌릴 수 없는 동작(삭제)은 한 번 더 확인 (브라우저 팝업 대신 그 자리에서)
// 첫 클릭 → 안내 문구와 [확인][취소], 확인을 누르면 onConfirm 실행
import { useState } from 'react';
import { SubmitButton } from '../../shared/ui/SubmitButton';

interface ConfirmButtonProps {
  label: string;
  ariaLabel?: string;
  warning: string;
  confirmLabel: string;
  pending: boolean;
  onConfirm: () => void;
}

export function ConfirmButton({
  label,
  ariaLabel,
  warning,
  confirmLabel,
  pending,
  onConfirm,
}: ConfirmButtonProps) {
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
    <span
      className="board-confirm"
      role="group"
      aria-label={ariaLabel ?? label}
    >
      <span className="board-confirm__text">{warning}</span>
      <SubmitButton
        type="button"
        pending={pending}
        onClick={onConfirm}
        className="button"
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
