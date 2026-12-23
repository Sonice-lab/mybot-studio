// 헤더 알림: 종 아이콘 · 미확인 수 배지 · 목록 드롭다운 (N01, F-NOT-002)
// 관리 화면(고객·운영자) 헤더 전용. 위젯(src/widget)에서는 쓰지 않음
// - 30초 폴링은 미확인 수만 갱신 (확인 처리 안 함)
// - 목록을 열면 화면에 보인 미확인 알림만 확인 처리 → 배지 다시 조회
// - Esc·바깥 클릭으로 닫힘, 닫히면 아이콘으로 포커스 복귀
import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { formatBadgeCount } from './notificationFormat';
import { NotificationPanel } from './NotificationPanel';
import { useUnreadCount } from './useUnreadCount';
import './notification.css';

function BellIcon() {
  return (
    <svg
      width="20"
      height="20"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path d="M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9" />
      <path d="M13.73 21a2 2 0 0 1-3.46 0" />
    </svg>
  );
}

export function NotificationBell() {
  const { count, refresh } = useUnreadCount();
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const panelId = useId();

  const close = useCallback((returnFocus: boolean) => {
    setOpen(false);
    if (returnFocus) buttonRef.current?.focus();
  }, []);

  // 열려 있는 동안만 Esc·바깥 클릭 감지
  useEffect(() => {
    if (!open) return;

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') close(true);
    };
    const handlePointerDown = (event: PointerEvent) => {
      if (!containerRef.current?.contains(event.target as Node)) close(false);
    };

    document.addEventListener('keydown', handleKeyDown);
    document.addEventListener('pointerdown', handlePointerDown);
    return () => {
      document.removeEventListener('keydown', handleKeyDown);
      document.removeEventListener('pointerdown', handlePointerDown);
    };
  }, [open, close]);

  const unread = count ?? 0;
  const label = unread > 0 ? `알림, 미확인 ${unread}건` : '알림';

  return (
    <div className="notification-bell" ref={containerRef}>
      <button
        ref={buttonRef}
        type="button"
        className="notification-bell__button"
        aria-label={label}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        onClick={() => (open ? close(false) : setOpen(true))}
      >
        <BellIcon />
        {unread > 0 && (
          <span className="notification-bell__badge" aria-hidden="true">
            {formatBadgeCount(unread)}
          </span>
        )}
      </button>
      {open && (
        <NotificationPanel
          id={panelId}
          onAcknowledged={refresh}
          onNavigate={() => close(false)}
        />
      )}
    </div>
  );
}
