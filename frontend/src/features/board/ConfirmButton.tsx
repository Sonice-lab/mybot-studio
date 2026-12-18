// 되돌릴 수 없는 동작(삭제)은 확인 창(모달)으로 한 번 더 묻는다
// 첫 클릭 → 모달에 안내 문구와 [취소][확인], 확인을 누르면 모달을 닫고 onConfirm 실행
// 모달: 열리면 [취소]에 초점(실수로 삭제되지 않게), Esc·바깥 클릭·취소로 닫힘,
//       Tab은 모달 안에서만 돌고, 닫히면 처음 눌렀던 버튼으로 초점이 돌아감
// 처리 중(pending)에는 처음 버튼이 "삭제 중…"으로 바뀌고 눌리지 않음
import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { createPortal } from 'react-dom';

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
  const triggerRef = useRef<HTMLButtonElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  const boxRef = useRef<HTMLDivElement>(null);
  const textId = useId();

  const close = useCallback(() => {
    setAsking(false);
    triggerRef.current?.focus();
  }, []);

  useEffect(() => {
    if (!asking) return;
    cancelRef.current?.focus();
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden'; // 뒤 화면이 스크롤되지 않게

    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        close();
        return;
      }
      if (event.key !== 'Tab') return;
      const buttons = boxRef.current?.querySelectorAll<HTMLButtonElement>(
        'button:not(:disabled)',
      );
      if (!buttons || buttons.length === 0) return;
      const first = buttons[0];
      const last = buttons[buttons.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.body.style.overflow = previousOverflow;
    };
  }, [asking, close]);

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        className="button"
        aria-label={ariaLabel}
        aria-haspopup="dialog"
        disabled={pending}
        onClick={() => setAsking(true)}
      >
        {pending ? `${label} 중…` : label}
      </button>
      {asking &&
        createPortal(
          <div
            className="board-modal"
            onMouseDown={(event) => {
              // 상자 바깥(어두운 부분)을 누르면 닫힘
              if (event.target === event.currentTarget) close();
            }}
          >
            <div
              ref={boxRef}
              className="board-modal__box"
              role="alertdialog"
              aria-modal="true"
              aria-label={ariaLabel ?? label}
              aria-describedby={textId}
            >
              <p id={textId} className="board-modal__text">
                {warning}
              </p>
              <div className="board-actions board-actions--end">
                <button
                  ref={cancelRef}
                  type="button"
                  className="button"
                  onClick={close}
                >
                  취소
                </button>
                <button
                  type="button"
                  className="button button--primary"
                  onClick={() => {
                    setAsking(false);
                    onConfirm();
                  }}
                >
                  {confirmLabel}
                </button>
              </div>
            </div>
          </div>,
          document.body,
        )}
    </>
  );
}
