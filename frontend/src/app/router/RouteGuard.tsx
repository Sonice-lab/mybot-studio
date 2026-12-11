// 주소별 접근 검사 — 화면 차단은 사용자 편의일 뿐, 권한은 서버가 항상 다시 검사함 (상세설계 15장)
// 규칙: 비로그인 → P02 / 필수정보 미입력 고객 → P04 / 역할이 다르면 접근 불가 / 이용 불가(403) → 접근 불가

import { Navigate, Outlet, useLocation } from 'react-router';
import { useAuth } from '../providers/useAuth';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import type { Role } from '../../shared/types/member';
import { homePath, paths } from './paths';

// 확인 중·확인 실패 화면 (세 가드가 함께 씀)
function AuthPending() {
  const { status, reloadMe } = useAuth();
  if (status === 'error') {
    return (
      <ErrorView
        message="로그인 정보를 확인하지 못했습니다."
        onRetry={() => void reloadMe()}
      />
    );
  }
  return <LoadingView />;
}

// 고객(/app/*)·운영자(/admin/*) 화면
export function RequireRole({ role }: { role: Role }) {
  const { status, me } = useAuth();
  const location = useLocation();

  if (status === 'loading' || status === 'error') return <AuthPending />;
  if (status === 'blocked') return <Navigate to={paths.FORBIDDEN} replace />;
  if (!me)
    return (
      <Navigate to={paths.P02} replace state={{ from: location.pathname }} />
    );
  if (me.role !== role) return <Navigate to={paths.FORBIDDEN} replace />;
  if (me.status === 'PROFILE_REQUIRED')
    return <Navigate to={paths.P04} replace />;
  return <Outlet />;
}

// P04 필수정보 입력: 필수정보 미입력 고객만
export function RequireProfileStep() {
  const { status, me } = useAuth();

  if (status === 'loading' || status === 'error') return <AuthPending />;
  if (status === 'blocked') return <Navigate to={paths.FORBIDDEN} replace />;
  if (!me) return <Navigate to={paths.P02} replace />;
  if (me.role !== 'CLIENT' || me.status !== 'PROFILE_REQUIRED') {
    return <Navigate to={homePath(me.role)} replace />;
  }
  return <Outlet />;
}

// P02 로그인: 이미 로그인했으면 원래 보던 주소 또는 역할별 첫 화면으로
export function PublicOnly() {
  const { status, me } = useAuth();
  const location = useLocation();

  if (status === 'loading') return <LoadingView />;
  if (me) {
    const from = (location.state as { from?: string } | null)?.from;
    // 기억한 주소가 내 역할 구역(고객 /app, 운영자 /admin)일 때만 돌아감, 아니면 역할별 첫 화면
    const area = me.role === 'ADMIN' ? '/admin' : '/app';
    const canReturn = from !== undefined && from.startsWith(area);
    return <Navigate to={canReturn ? from : homePath(me.role)} replace />;
  }
  return <Outlet />;
}
