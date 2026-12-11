// 처리 중 잠금 버튼: pending인 동안 다시 누를 수 없음 (결제·견적처럼 두 번 눌리면 안 되는 작업)
// 버튼 잠금은 편의일 뿐, 중복 처리는 서버가 막음
import type { ButtonHTMLAttributes } from 'react';

interface SubmitButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  pending: boolean;
  pendingText?: string;
}

export function SubmitButton({
  pending,
  pendingText = '처리 중…',
  disabled,
  children,
  type = 'submit',
  className = 'button button--primary',
  ...rest
}: SubmitButtonProps) {
  return (
    <button
      {...rest}
      type={type}
      className={className}
      disabled={disabled || pending}
      aria-busy={pending}
    >
      {pending ? pendingText : children}
    </button>
  );
}
