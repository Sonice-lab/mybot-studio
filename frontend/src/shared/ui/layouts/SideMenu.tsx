import { NavLink } from 'react-router';

export interface MenuItem {
  label: string;
  to: string;
  end?: boolean; // 하위 주소에서는 강조하지 않을 때 (예: 대시보드 /admin)
  disabled?: boolean; // P1처럼 아직 열지 않은 메뉴
}

export function SideMenu({
  label,
  items,
}: {
  label: string;
  items: MenuItem[];
}) {
  return (
    <nav className="side-menu" aria-label={label}>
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
