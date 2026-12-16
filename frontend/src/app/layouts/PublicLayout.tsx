// P01 서비스 소개 · P02 로그인 · P04 필수정보 · 접근 불가 · 없는 주소 — 사이드 메뉴 없음
// 로그인한 상태면 사용자 이름과 로그아웃을 보여 줌 (P04에서 계정을 바꿀 수 있게)
// 비로그인이면 로그인 버튼(P02)을 보여 줌 — 로그인 화면(P02) 자체에서는 숨김 (#228)
import { Outlet, useLocation } from 'react-router';
import { AppFooter } from '../../shared/ui/layouts/AppFooter';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { useAuth } from '../providers/useAuth';
import { paths } from '../router/paths';
import { useLogout } from '../router/useLogout';
import './layout.css';

export function PublicLayout() {
  const { status, me } = useAuth();
  const logout = useLogout();
  const location = useLocation();
  const signedIn = status === 'authenticated' && me !== null;
  // 확인 중(loading)·확인 실패(error)에는 버튼이 깜빡이지 않게 비로그인(anonymous)일 때만
  const showLogin = status === 'anonymous' && location.pathname !== paths.P02;

  return (
    <div className="layout layout--public">
      <AppHeader
        homeTo="/"
        userName={signedIn ? me.name : null}
        onLogout={signedIn ? () => void logout() : undefined}
        loginTo={showLogin ? paths.P02 : undefined}
        showNotification={false}
      />
      <main className="layout__main">
        <Outlet />
      </main>
      <AppFooter />
    </div>
  );
}
