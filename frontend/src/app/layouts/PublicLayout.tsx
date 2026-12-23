// P01 서비스 소개 · P02 로그인 · P04 필수정보 · 접근 불가 · 없는 주소 — 사이드 메뉴 없음
// 로그인한 상태면 사용자 이름과 로그아웃을 보여 줌 (P04에서 계정을 바꿀 수 있게)
// 비로그인이면 시작 버튼(P02)을 보여 줌 — 로그인 화면(P02) 자체에서는 숨김 (#228)
// 서비스 소개(P01)에서만 가운데 구역 메뉴를 보여 줌 (#25)
// 로그인한 채 P01을 보면 이름 오른쪽에 내 작업 화면으로 가는 메뉴를 보여 줌 (고객: 내 메뉴, 운영자: 관리자 메뉴)
import { Outlet, useLocation } from 'react-router';
import { AppFooter } from '../../shared/ui/layouts/AppFooter';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { HeaderMenu } from '../../shared/ui/layouts/HeaderMenu';
import { useAuth } from '../providers/useAuth';
import { paths } from '../router/paths';
import { useLogout } from '../router/useLogout';
import { ADMIN_MENU, CLIENT_MENU, INTRO_MENU } from './menus';
import './layout.css';

export function PublicLayout() {
  const { status, me } = useAuth();
  const logout = useLogout();
  const location = useLocation();
  const signedIn = status === 'authenticated' && me !== null;
  // 확인 중(loading)·확인 실패(error)에는 버튼이 깜빡이지 않게 비로그인(anonymous)일 때만
  const isIntro = location.pathname === paths.P01;
  // 필수정보 입력 전(PROFILE_REQUIRED)에는 어느 메뉴도 열 수 없어 숨김
  const showMyMenu = isIntro && signedIn && me.status !== 'PROFILE_REQUIRED';
  const showLogin = status === 'anonymous' && location.pathname !== paths.P02;

  return (
    <div className="layout layout--public">
      <div className="layout__viewport">
        <AppHeader
          homeTo="/"
          userName={signedIn ? me.name : null}
          onLogout={signedIn ? () => void logout() : undefined}
          loginTo={showLogin ? paths.P02 : undefined}
          showNotification={false}
          navItems={isIntro ? INTRO_MENU : undefined}
          menu={
            showMyMenu &&
            (me.role === 'ADMIN' ? (
              <HeaderMenu label="관리자 메뉴" items={ADMIN_MENU} />
            ) : (
              <HeaderMenu label="내 메뉴" items={CLIENT_MENU} />
            ))
          }
        />
        <main className="layout__main">
          <Outlet />
        </main>
      </div>
      <AppFooter />
    </div>
  );
}
