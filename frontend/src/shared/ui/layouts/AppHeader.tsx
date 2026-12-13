// 공통 헤더: 서비스 이름 · 알림 자리(#91) · 사용자 이름 · 로그아웃 (화면 설계 2장)
// 알림 컴포넌트는 features에 있으므로 레이아웃(app)이 notification으로 넘겨줌 (shared → features 참조 금지)
import type { ReactNode } from 'react';
import { Link } from 'react-router';

interface AppHeaderProps {
  homeTo: string;
  userName?: string | null;
  onLogout?: () => void;
  // 공개 화면(P04 등)에서는 알림을 띄우지 않음
  // (필수정보 미입력 상태에서 알림 API를 부르면 403 PROFILE_REQUIRED가 반복될 수 있음)
  showNotification?: boolean;
  notification?: ReactNode; // N01 헤더 알림 (#91, features/notification)
}

export function AppHeader({
  homeTo,
  userName,
  onLogout,
  showNotification = true,
  notification,
}: AppHeaderProps) {
  return (
    <header className="app-header">
      <Link to={homeTo} className="app-header__brand">
        MyBot Studio
      </Link>
      {onLogout && (
        <div className="app-header__actions">
          {/* N01 사이트 알림 — 아이콘·미확인 수·목록 (#91) */}
          {showNotification && notification && (
            <div className="app-header__notification">{notification}</div>
          )}
          {userName && <span className="app-header__user">{userName}</span>}
          <button type="button" className="button" onClick={onLogout}>
            로그아웃
          </button>
        </div>
      )}
    </header>
  );
}
