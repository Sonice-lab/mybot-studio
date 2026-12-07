// P01 서비스 소개 · P02 로그인 · P04 필수정보 · 접근 불가 — 사이드 메뉴 없음
import { Outlet } from 'react-router';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import './layout.css';

export function PublicLayout() {
  return (
    <div className="layout layout--public">
      <AppHeader homeTo="/" />
      <main className="layout__main">
        <Outlet />
      </main>
    </div>
  );
}
