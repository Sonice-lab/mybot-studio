// 로그인 화면(P02)에 한 번 보여 줄 로그아웃 이유. 탭 안에서만 남고(sessionStorage), 정해 둔 값만 저장
// - withdrawn: 탈퇴 완료 후 로그아웃
// - session-ended: 로그인 중이던 화면에서 토큰 갱신까지 실패 (다른 곳 로그인으로 세션 폐기, 로그인 시간 만료)
export type LogoutReason = 'withdrawn' | 'session-ended';

const KEY = 'mybot.logoutReason';

export function setLogoutReason(reason: LogoutReason): void {
  try {
    sessionStorage.setItem(KEY, reason);
  } catch {
    // 저장소를 못 쓰면 안내만 빠짐
  }
}

export function readLogoutReason(): LogoutReason | null {
  try {
    const value = sessionStorage.getItem(KEY);
    return value === 'withdrawn' || value === 'session-ended' ? value : null;
  } catch {
    return null;
  }
}

export function clearLogoutReason(): void {
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    // 무시
  }
}
