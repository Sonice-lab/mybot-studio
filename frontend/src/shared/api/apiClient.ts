// 서버 API 호출 공통 함수 — 화면에서는 fetch 대신 이것만 사용
// 하는 일: /api/v1 붙이기, {"data"} 벗기기, 토큰·CSRF·개발용 헤더, 401 갱신 1회, 공통 오류(ApiError)
// 근거: docs/api.md 2장·부록(JWT), docs/detailed-design.md 15장, 백엔드 SecurityConfig(csrf.spa)

import { ApiError } from './ApiError';
import { getDevUser } from './devAuth';
import { getAccessToken, setAccessToken } from './tokenStore';

const BASE_URL = '/api/v1';
const REFRESH_PATH = '/auth/refresh';
const UNSAFE_METHODS = ['POST', 'PUT', 'PATCH', 'DELETE'];

// ---- AuthProvider가 등록하는 알림 (apiClient → 로그인 상태 갱신) ----
interface AuthHandlers {
  onUnauthenticated: () => void; // 토큰 갱신까지 실패 → 로그아웃 상태로
  onProfileRequired: () => void; // 403 PROFILE_REQUIRED → /me 다시 조회 → P04로
}

let authHandlers: AuthHandlers | null = null;

export function setAuthHandlers(handlers: AuthHandlers | null): void {
  authHandlers = handlers;
}

// ---- CSRF: 서버가 내려 준 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 그대로 보냄 ----
function readCookie(name: string): string | null {
  const found = document.cookie
    .split('; ')
    .find((part) => part.startsWith(`${name}=`));
  return found ? decodeURIComponent(found.substring(name.length + 1)) : null;
}

function buildHeaders(
  method: string,
  hasBody: boolean,
  withAuth: boolean,
): Headers {
  const headers = new Headers({ Accept: 'application/json' });
  if (hasBody) headers.set('Content-Type', 'application/json');

  // refresh는 쿠키로만 인증: 만료된 Bearer를 붙이면 Spring Security 필터가 컨트롤러 전에 401을 냄
  const token = withAuth ? getAccessToken() : null;
  if (token) headers.set('Authorization', `Bearer ${token}`);

  if (UNSAFE_METHODS.includes(method)) {
    const csrf = readCookie('XSRF-TOKEN');
    if (csrf) headers.set('X-XSRF-TOKEN', csrf);
  }

  const devUser = getDevUser(); // 개발 모드에서만 값이 있음
  if (devUser) {
    headers.set('X-Dev-User-Id', devUser.id);
    headers.set('X-Dev-Role', devUser.role);
  }
  return headers;
}

// ---- 응답 처리 ----
async function toApiError(response: Response): Promise<ApiError> {
  try {
    const body = (await response.json()) as {
      code?: string;
      message?: string;
      requestId?: string;
      fieldErrors?: { field: string; message: string }[];
    };
    return new ApiError(
      response.status,
      body.code ?? 'UNKNOWN_ERROR',
      body.message ?? '요청을 처리하지 못했습니다.',
      body.requestId ?? response.headers.get('X-Request-Id'),
      body.fieldErrors ?? [],
    );
  } catch {
    // 본문이 JSON이 아님 (프록시 오류 등)
    return new ApiError(
      response.status,
      'UNKNOWN_ERROR',
      '요청을 처리하지 못했습니다.',
    );
  }
}

async function readData<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  if (!text) return undefined as T;
  const body = JSON.parse(text) as { data: T };
  return body.data;
}

async function send(
  method: string,
  path: string,
  body?: unknown,
): Promise<Response> {
  // FormData는 그대로 보냄 (JSON 변환·Content-Type 지정 없이 → 브라우저가 boundary를 붙임)
  const isFormData = body instanceof FormData;
  try {
    return await fetch(`${BASE_URL}${path}`, {
      method,
      headers: buildHeaders(
        method,
        body !== undefined && !isFormData,
        path !== REFRESH_PATH,
      ),
      body:
        body === undefined
          ? undefined
          : isFormData
            ? body
            : JSON.stringify(body),
      credentials: 'same-origin', // Refresh·CSRF 쿠키 전송
    });
  } catch {
    throw new ApiError(
      0,
      'NETWORK_ERROR',
      '서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.',
    );
  }
}

// ---- Access Token 갱신: 동시에 401이 여러 개 나도 갱신 요청은 1번만 (보안 부록 "갱신 요청 합치기") ----
// - 같은 탭: refreshing Promise 하나를 같이 기다림
// - 여러 탭(#66): Refresh 토큰이 갱신마다 바뀌므로(회전), 탭들이 옛 쿠키로 동시에 갱신하면 늦은 탭이 401
//   → navigator.locks로 모든 탭이 한 줄로 갱신. 기다리는 동안 앞 탭이 받은 새 쿠키를 같이 쓰게 됨
//   (locks는 HTTPS·localhost에서만 있음. 없으면 기존처럼 탭 안에서만 합침)
const REFRESH_LOCK_NAME = 'mybot-auth-refresh';
let refreshing: Promise<boolean> | null = null;

async function postRefresh(): Promise<boolean> {
  const response = await send('POST', REFRESH_PATH);
  if (!response.ok) return false;
  const data = await readData<{ accessToken: string; expiresIn: number }>(
    response,
  );
  setAccessToken(data.accessToken);
  return true;
}

function refreshAccessToken(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        if ('locks' in navigator) {
          return await navigator.locks.request(REFRESH_LOCK_NAME, postRefresh);
        }
        return await postRefresh();
      } catch {
        return false;
      } finally {
        refreshing = null;
      }
    })();
  }
  return refreshing;
}

async function request<T>(
  method: string,
  path: string,
  body?: unknown,
): Promise<T> {
  let response = await send(method, path, body);

  // 401 → 갱신 1회 후 재시도 (#10 전에는 갱신 주소가 없어 실패 → 로그아웃 상태)
  if (response.status === 401 && path !== REFRESH_PATH) {
    const refreshed = await refreshAccessToken();
    if (refreshed) {
      response = await send(method, path, body);
    }
  }

  if (response.ok) return readData<T>(response);

  const error = await toApiError(response);
  if (error.status === 401) {
    setAccessToken(null);
    authHandlers?.onUnauthenticated();
  } else if (error.status === 403 && error.code === 'PROFILE_REQUIRED') {
    authHandlers?.onProfileRequired();
  }
  throw error;
}

export const apiClient = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T>(path: string, body?: unknown) => request<T>('PUT', path, body),
  patch: <T>(path: string, body?: unknown) => request<T>('PATCH', path, body),
  delete: <T>(path: string) => request<T>('DELETE', path),
};
