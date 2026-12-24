import { useId, useState } from 'react';
import { Link, NavLink } from 'react-router';
import { ChevronIcon } from './ChevronIcon';

export interface MenuItem {
  label: string;
  to: string;
  end?: boolean; // 하위 주소에서는 강조하지 않을 때 (예: 대시보드 /admin)
  disabled?: boolean; // P1처럼 아직 열지 않은 메뉴
}

interface MenuGroup {
  label: string;
  items: readonly MenuItem[];
}

// 메뉴 맨 위의 접이식 묶음 (서비스 소개 구역으로 이동). 처음에는 접혀 있음
function GuideGroup({ label, items }: MenuGroup) {
  const [open, setOpen] = useState(false);
  const listId = useId();
  return (
    <div className="side-menu__guide">
      <button
        type="button"
        className="side-menu__toggle"
        aria-expanded={open}
        aria-controls={open ? listId : undefined}
        onClick={() => setOpen((prev) => !prev)}
      >
        {label}
        <ChevronIcon open={open} />
      </button>
      {open && (
        <ul id={listId}>
          {items.map((item) => (
            <li key={item.to}>
              <Link
                to={item.to}
                className="side-menu__link side-menu__link--sub"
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

export function SideMenu({
  label,
  items,
  guide,
}: {
  label: string;
  items: MenuItem[];
  guide?: MenuGroup;
}) {
  return (
    <nav className="side-menu" aria-label={label}>
      {guide && <GuideGroup {...guide} />}
      <ul>
        {items.map((item) =>
          item.disabled ? (
            <li key={item.label}>
              <span
                className="side-menu__link side-menu__link--disabled"
                aria-disabled="true"
              >
                {item.label}
              </span>
            </li>
          ) : (
            <li key={item.label}>
              <NavLink to={item.to} end={item.end} className="side-menu__link">
                {item.label}
              </NavLink>
            </li>
          ),
        )}
      </ul>
    </nav>
  );
}
