// 레이아웃은 로그인 정보(useAuth)·주소(paths)를 써서 app에 둠 (shared는 app·pages를 가져다 쓰지 않음)
// 고객 화면 (C01~C12) — 사이드 메뉴 7개 (화면 설계 2장, 공지 C18 추가 #227)
import { Outlet } from 'react-router';
import { paths } from '../router/paths';
import { useAuth } from '../providers/useAuth';
import { useLogout } from '../router/useLogout';
import { NotificationBell } from '../../features/notification/NotificationBell';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { SideMenu, type MenuItem } from '../../shared/ui/layouts/SideMenu';
import './layout.css';
import { AppFooter } from '../../shared/ui/layouts/AppFooter';

const CLIENT_MENU: MenuItem[] = [
  { label: '내 챗봇', to: paths.C01 },
  { label: '제작 신청', to: paths.C02 },
  { label: '상담 내역', to: paths.C03 },
  { label: '토큰 결제', to: paths.C10 },
  { label: '결제 및 환불', to: paths.C11 },
  { label: '회원정보', to: paths.C16 }, // C16 (1차는 수정만)
  { label: '공지', to: paths.C18 }, // C18 (#227)
];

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
          <SideMenu label="고객 메뉴" items={CLIENT_MENU} />
          <main className="layout__main">
            <Outlet />
          </main>
        </div>
      </div>
      <AppFooter />
    </div>
  );
}
