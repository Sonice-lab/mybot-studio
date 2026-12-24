// 헤더 드롭다운 메뉴 (서비스 소개에서 내 작업 화면으로 이동)
// Esc·바깥 클릭·항목 선택으로 닫힘, Esc로 닫으면 버튼으로 포커스 복귀 (알림 종과 같은 동작)
import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router';
import { ChevronIcon } from './ChevronIcon';
import type { MenuItem } from './SideMenu';

export function HeaderMenu({
  label,
  items,
}: {
  label: string;
  items: readonly MenuItem[];
}) {
  const [open, setOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const listId = useId();

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return;
      setOpen(false);
      buttonRef.current?.focus();
    };
    const onPointerDown = (event: PointerEvent) => {
      if (!containerRef.current?.contains(event.target as Node)) setOpen(false);
    };
    document.addEventListener('keydown', onKeyDown);
    document.addEventListener('pointerdown', onPointerDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      document.removeEventListener('pointerdown', onPointerDown);
    };
  }, [open]);

  return (
    <div className="header-menu" ref={containerRef}>
      <button
        ref={buttonRef}
        type="button"
        className="button header-menu__button"
        aria-expanded={open}
        aria-controls={open ? listId : undefined}
        onClick={() => setOpen((prev) => !prev)}
      >
        {label}
        <ChevronIcon open={open} />
      </button>
      {open && (
        <ul id={listId} className="header-menu__list" aria-label={label}>
          {items.map((item) => (
            <li key={item.to}>
              <Link
                to={item.to}
                className="header-menu__link"
                onClick={() => setOpen(false)}
              >
                {item.label}
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
