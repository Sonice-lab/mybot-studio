import { useContext } from 'react';
import { AuthContext, type AuthContextValue } from './AuthContext';

// 화면에서 로그인 정보 사용: const { me, reloadMe, logout } = useAuth();
export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) {
    throw new Error('useAuth는 AuthProvider 안에서만 쓸 수 있습니다.');
  }
  return value;
}
