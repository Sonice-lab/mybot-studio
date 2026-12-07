// 앱 시작 시 GET /me로 "나는 누구인가"를 확인해 보관 (API-02-04, 상세설계 15장)
// /me는 필수정보 미입력 고객에게도 200 + status: PROFILE_REQUIRED를 줌 → RouteGuard가 P04로 보냄
// 비활성·탈퇴는 403 → blocked

import {
  useCallback,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { apiClient, setAuthHandlers } from '../../shared/api/apiClient';
import { clearDevUser } from '../../shared/api/devAuth';
import { setAccessToken } from '../../shared/api/tokenStore';
import type { MemberView } from '../../shared/types/member';
import {
  AuthContext,
  type AuthContextValue,
  type AuthStatus,
} from './AuthContext';

interface AuthState {
  status: AuthStatus;
  me: MemberView | null;
}

// /me를 조회해 다음 로그인 상태를 "계산만" 함 (상태 변경은 부르는 쪽에서)
// effect 안에서 setState를 바로 부르지 않기 위해 분리 (react-hooks/set-state-in-effect)
async function fetchAuthState(): Promise<AuthState> {
  try {
    const me = await apiClient.get<MemberView>('/me');
    return { status: 'authenticated', me };
  } catch (error) {
    if (error instanceof ApiError && error.status === 401)
      return { status: 'anonymous', me: null };
    if (error instanceof ApiError && error.status === 403)
      return { status: 'blocked', me: null };
    return { status: 'error', me: null };
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({
    status: 'loading',
    me: null,
  });

  // 화면에서 다시 조회할 때 (예: #26 P04 저장 후, 오류 화면의 재시도)
  const reloadMe = useCallback(async () => {
    setState(await fetchAuthState());
  }, []);

  const logout = useCallback(async () => {
    try {
      await apiClient.post('/auth/logout'); // API-02-06 (#10 전에는 주소가 없어 실패해도 무시)
    } catch {
      // 로그아웃은 서버 응답과 관계없이 화면에서 끝냄
    }
    setAccessToken(null);
    clearDevUser();
    setState({ status: 'anonymous', me: null });
  }, []);

  useEffect(() => {
    let ignore = false; // 화면이 사라진 뒤 늦게 온 응답은 무시

    // apiClient가 401(갱신 실패)·403 PROFILE_REQUIRED를 받으면 로그인 상태를 갱신
    setAuthHandlers({
      onUnauthenticated: () => setState({ status: 'anonymous', me: null }),
      onProfileRequired: () => {
        void fetchAuthState().then((next) => setState(next));
      },
    });

    // 앱 시작 시 1번 조회 — 응답이 온 뒤 콜백에서 상태 변경
    void fetchAuthState().then((next) => {
      if (!ignore) setState(next);
    });

    return () => {
      ignore = true;
      setAuthHandlers(null);
    };
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({ status: state.status, me: state.me, reloadMe, logout }),
    [state, reloadMe, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
