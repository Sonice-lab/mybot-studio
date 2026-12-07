// 개발용 가짜 로그인 (구글 로그인 #10 전까지)
// 백엔드 DevLoginFilter(local·test 프로파일)가 X-Dev-User-Id / X-Dev-Role 헤더로 로그인한 척을 해 줌
// 회원은 #26 로컬 시드(db/seed/local): 1·2 고객, 3·4 운영자, 5 필수정보 미입력 고객
// 저장하는 값은 회원 번호뿐(토큰 아님). 운영 빌드(import.meta.env.DEV = false)에서는 항상 null

import type { Role } from '../types/member';

export interface DevUser {
  id: string;
  role: Role;
}

const STORAGE_KEY = 'mybot.devUser';

export function getDevUser(): DevUser | null {
  if (!import.meta.env.DEV) return null;
  const raw = sessionStorage.getItem(STORAGE_KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as DevUser;
  } catch {
    return null;
  }
}

export function setDevUser(user: DevUser): void {
  if (!import.meta.env.DEV) return;
  sessionStorage.setItem(STORAGE_KEY, JSON.stringify(user));
}

export function clearDevUser(): void {
  if (!import.meta.env.DEV) return;
  sessionStorage.removeItem(STORAGE_KEY);
}
