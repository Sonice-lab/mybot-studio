// 공통 헤더: 서비스 이름 · 알림 자리(#91) · 사용자 이름 · 로그아웃 (화면 설계 2장)
import { Link } from 'react-router';

interface AppHeaderProps {
  homeTo: string;
  userName?: string | null;
  onLogout?: () => void;
}

export function AppHeader({ homeTo, userName, onLogout }: AppHeaderProps) {
  return (
    <header className="app-header">
      <Link to={homeTo} className="app-header__brand">
        MyBot Studio
      </Link>
      {onLogout && (
        <div className="app-header__actions">
          {/* N01 사이트 알림 자리 — #91에서 알림 아이콘·미확인 수를 넣음 */}
          <div className="app-header__notification" />
          {userName && <span className="app-header__user">{userName}</span>}
          <button type="button" className="button" onClick={onLogout}>
            로그아웃
          </button>
        </div>
      )}
    </header>
  );
}
