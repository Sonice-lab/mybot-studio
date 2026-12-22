// 레이아웃은 로그인 정보(useAuth)·주소(paths)를 써서 app에 둠 (shared는 app·pages를 가져다 쓰지 않음)
// 운영자 화면 (O01~O13) — 사이드 메뉴는 5개 (화면 설계 2장, 업무 규칙 3.3, 공지 O16 추가 #227)
// O03·O05·O06·O07(제작 작업 내부), O04(문의 채팅방), O09(환불 상세), O10(대시보드 하위)은 메뉴가 아니라 화면 안에서 이동
import { Outlet } from 'react-router';
import { paths } from '../router/paths';
import { useAuth } from '../providers/useAuth';
import { useLogout } from '../router/useLogout';
import { NotificationBell } from '../../features/notification/NotificationBell';
import { AppHeader } from '../../shared/ui/layouts/AppHeader';
import { SideMenu, type MenuItem } from '../../shared/ui/layouts/SideMenu';
import './layout.css';
import { AppFooter } from '../../shared/ui/layouts/AppFooter';

const ADMIN_MENU: MenuItem[] = [
  { label: '대시보드', to: paths.O01, end: true },
  { label: '제작', to: paths.O02 },
  { label: '문의', to: paths.O13 },
  { label: '환불', to: paths.O08 },
  { label: '공지', to: paths.O16 }, // O16 (#227)
];

export function AdminLayout() {
  const { me } = useAuth();
  const logout = useLogout();
  return (
    <div className="layout">
      <div className="layout__viewport">
        <AppHeader
          homeTo={paths.O01}
          userName={me?.name}
          onLogout={() => void logout()}
          notification={<NotificationBell />}
        />
        <div className="layout__body">
          <SideMenu label="운영자 메뉴" items={ADMIN_MENU} />
          <main className="layout__main">
            <Outlet />
          </main>
        </div>
      </div>
      <AppFooter />
    </div>
  );
}
