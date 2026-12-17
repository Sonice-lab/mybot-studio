// 방문자 위젯 API (#30 API-06-13, #49 API-06-14)
// 관리 화면 apiClient는 로그인 토큰·재발급 처리가 붙어 있어 쓰지 않음 (위젯은 관리 인증과 분리)

export interface PublicSettings {
  botName: string | null;
  siteName: string | null;
  welcome: string | null;
  color: string | null;
  contactText: string | null;
  contactUrl: string | null;
}

export interface WidgetSession {
  token: string; // 메모리에만 보관 (쿠키·storage X)
  expiresAt: string;
  publicSettings: PublicSettings;
}

// 이전 문답 한 쌍 (#81)
export interface Turn {
  question: string;
  answer: string;
}

export type QuestionOutcome = 'ANSWERED' | 'FALLBACK' | 'INSUFFICIENT_TOKEN' | 'ERROR';

export interface QuestionResponse {
  outcome: QuestionOutcome;
  answer: string | null;
  chargedTokens: number;
  contactText: string | null;
  contactUrl: string | null;
}

// status 0 = 응답을 못 받음(네트워크 끊김 등)
export class WidgetApiError extends Error {
  readonly status: number;
  readonly code: string | null;

  constructor(status: number, code: string | null, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

async function post<T>(path: string, body: unknown, token?: string): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;

  let res: Response;
  try {
    res = await fetch(`/api/v1/widget/${path}`, { method: 'POST', headers, body: JSON.stringify(body) });
  } catch {
    throw new WidgetApiError(0, null, '네트워크 연결을 확인해 주세요.');
  }

  const json = await res.json().catch(() => null);
  if (!res.ok) {
    throw new WidgetApiError(res.status, json?.code ?? null, json?.message ?? '일시적인 오류가 발생했습니다.');
  }
  return json.data as T;
}

export const widgetApi = {
  createSession: (publicId: string, parentOrigin: string) =>
    post<WidgetSession>(`${encodeURIComponent(publicId)}/sessions`, { parentOrigin }),

  ask: (publicId: string, token: string, requestKey: string, question: string, context: Turn[]) =>
    post<QuestionResponse>(
      `${encodeURIComponent(publicId)}/questions`,
      { requestKey, question, context: context.length > 0 ? context : undefined },
      token,
    ),
};
