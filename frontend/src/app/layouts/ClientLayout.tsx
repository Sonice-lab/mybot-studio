// 레이아웃은 로그인 정보(useAuth)·주소(paths)를 써서 app에 둠 (shared는 app·pages를 가져다 쓰지 않음)
// 고객 화면 (C01~C12) — 사이드 메뉴 7개 (화면 설계 2장, 공지 C18 추가 #227)
import { Outlet } from 'react-router';
import { paths } from '../router/paths';
import { useAuth } from '../providers/useAuth';
import { useLogout } from '../router/useLogout';
import { NotificationBell } from '../../features/notification/NotificationBell';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { SideMenu } from '../../shared/ui/layouts/SideMenu';
import { CLIENT_MENU, INTRO_MENU } from './menus';
import './layout.css';
import { AppFooter } from '../../shared/ui/layouts/AppFooter';

export function ClientLayout() {
  const { me } = useAuth();
  const logout = useLogout();
  return (
    <div className="layout">
      <div className="layout__viewport">
        <AppHeader
          homeTo={paths.C01}
          userName={me?.name}
          onLogout={() => void logout()}
          notification={<NotificationBell />}
        />
        <div className="layout__body">
          <SideMenu
            label="고객 메뉴"
            items={CLIENT_MENU}
            guide={{ label: '이용 안내', items: INTRO_MENU }}
          />
          <main className="layout__main">
            <Outlet />
          </main>
        </div>
      </div>
      <AppFooter />
    </div>
  );
}
