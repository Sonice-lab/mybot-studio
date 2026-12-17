// 공통 헤더: 왼쪽 서비스 이름·한 줄 소개 · 가운데 메뉴(선택) · 오른쪽 알림 뱃지(#91) · 사용자 이름 · 로그아웃 / 비로그인이면 시작 버튼 (화면 설계 2장, #228, #25)
// 알림 컴포넌트는 features에 있으므로 레이아웃(app)이 notification으로 넘겨줌 (shared → features 참조 금지)
// 가운데 메뉴(navItems)는 서비스 소개(P01)처럼 한 화면 안에서 구역으로 이동할 때만 레이아웃이 넘겨줌
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import './AppHeader.css';

export interface HeaderNavItem {
  label: string;
  href: string; // 같은 화면 안의 구역 주소 (예: #intro-fields)
}

interface AppHeaderProps {
  homeTo: string;
  userName?: string | null;
  onLogout?: () => void;
  // 비로그인일 때 보여 줄 시작 버튼의 이동 주소 (없으면 버튼을 띄우지 않음)
  loginTo?: string;
  // 공개 화면(P04 등)에서는 알림을 띄우지 않음
  // (필수정보 미입력 상태에서 알림 API를 부르면 403 PROFILE_REQUIRED가 반복될 수 있음)
  showNotification?: boolean;
  notification?: ReactNode; // N01 헤더 알림 (#91, features/notification)
  navItems?: readonly HeaderNavItem[];
}

export function AppHeader({
  homeTo,
  userName,
  onLogout,
  loginTo,
  showNotification = true,
  notification,
  navItems,
}: AppHeaderProps) {
  return (
    <header className="app-header">
      <Link to={homeTo} className="app-header__brand">
        <img src="/mybot-logo-temp.png" alt="" className="app-header__logo" />
        <span className="app-header__brand-text">
          <span className="app-header__brand-name">MyBot Studio</span>
          <span className="app-header__tagline">
            우리 일터 맞춤형 챗봇 서비스
          </span>
        </span>
      </Link>
      {navItems && navItems.length > 0 && (
        <nav className="app-header__nav" aria-label="서비스 소개 메뉴">
          {navItems.map((item) => (
            <a
              key={item.href}
              href={item.href}
              className="app-header__nav-link"
            >
              {item.label}
            </a>
          ))}
        </nav>
      )}
      {onLogout ? (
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
      ) : (
        loginTo && (
          <div className="app-header__actions">
            <Link to={loginTo} className="button button--brand">
              Google로 시작하기
            </Link>
          </div>
        )
      )}
    </header>
  );
}
