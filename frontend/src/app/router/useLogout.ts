// 로그아웃 후 항상 로그인 화면(P02)으로 이동
// (AuthProvider는 라우터 바깥이라 이동을 못 해서, 라우터 안의 화면에서 쓰는 훅으로 분리)
import { useCallback } from 'react';
import { useNavigate } from 'react-router';
import { useAuth } from '../providers/useAuth';
import { paths } from './paths';

export function useLogout(): () => Promise<void> {
  const { logout } = useAuth();
  const navigate = useNavigate();

  return useCallback(async () => {
    await logout();
    navigate(paths.P02, { replace: true }); // 이전 주소를 기억하지 않음 → 다른 역할로 로그인해도 안전
  }, [logout, navigate]);
}
