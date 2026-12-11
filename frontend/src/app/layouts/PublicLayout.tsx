// P01 서비스 소개 · P02 로그인 · P04 필수정보 · 접근 불가 · 없는 주소 — 사이드 메뉴 없음
// 로그인한 상태면 사용자 이름과 로그아웃을 보여 줌 (P04에서 계정을 바꿀 수 있게)
import { Outlet } from 'react-router';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { useAuth } from '../providers/useAuth';
import { useLogout } from '../router/useLogout';
import './layout.css';

export function PublicLayout() {
  const { status, me } = useAuth();
  const logout = useLogout();
  const signedIn = status === 'authenticated' && me !== null;

  return (
    <div className="layout layout--public">
      <AppHeader
        homeTo="/"
        userName={signedIn ? me.name : null}
        onLogout={signedIn ? () => void logout() : undefined}
        showNotification={false}
      />
      <main className="layout__main">
        <Outlet />
      </main>
    </div>
  );
}
