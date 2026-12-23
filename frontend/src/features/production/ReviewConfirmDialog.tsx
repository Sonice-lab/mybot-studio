import { useId, type ReactNode, type RefObject } from 'react';

export function ReviewConfirmDialog({
  dialog,
  title,
  message,
  confirmLabel,
  onConfirm,
}: {
  dialog: RefObject<HTMLDialogElement | null>;
  title: string;
  message: ReactNode;
  confirmLabel: string;
  onConfirm: () => void;
}) {
  const titleId = useId();
  const messageId = useId();

  return (
    <dialog
      ref={dialog}
      className="o05-confirm-dialog"
      aria-labelledby={titleId}
      aria-describedby={messageId}
    >
      <h2 id={titleId}>{title}</h2>
      <p id={messageId}>{message}</p>
      <div className="o05-decision-actions">
        <button type="button" className="button" autoFocus onClick={() => dialog.current?.close()}>
          취소
        </button>
        <button
          type="button"
          className="button button--primary"
          onClick={() => {
            dialog.current?.close();
            onConfirm();
          }}
        >
          {confirmLabel}
        </button>
      </div>
    </dialog>
  );
}
