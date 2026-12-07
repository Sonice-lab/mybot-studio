// Access Token 보관: 메모리(변수)에만 둠 — localStorage·sessionStorage 금지 (보안 부록 JWT 적용 기준)
// 새로고침하면 사라지는 것이 정상이며, 그때는 POST /auth/refresh(Refresh 쿠키)로 복원함 (#10)

let accessToken: string | null = null;

export function getAccessToken(): string | null {
  return accessToken;
}

export function setAccessToken(token: string | null): void {
  accessToken = token;
}
