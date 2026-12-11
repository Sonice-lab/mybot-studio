// 로그인 정보 컨텍스트 (컴포넌트·훅과 파일을 나눈 이유: react-refresh 린트 규칙)

import { createContext } from 'react';
import type { MemberView } from '../../shared/types/member';

export type AuthStatus =
  | 'loading' // /me 확인 중
  | 'anonymous' // 비로그인 (401)
  | 'blocked' // 비활성·탈퇴 등 이용 불가 (/me 403)
  | 'error' // 네트워크 등으로 확인 실패 → 재시도
  | 'authenticated';

export interface AuthContextValue {
  status: AuthStatus;
  me: MemberView | null; // authenticated일 때만 값이 있음
  reloadMe: () => Promise<void>; // /me 다시 조회 (예: #26 P04 저장 후)
  logout: () => Promise<void>;
}

export const AuthContext = createContext<AuthContextValue | null>(null);
