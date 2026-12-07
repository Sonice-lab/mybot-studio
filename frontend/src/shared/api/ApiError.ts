// 서버 실패 응답 공통 형식 (백엔드 global/error/ErrorResponse, API 2장)
// {"code":"QUOTE_EXPIRED","message":"...","requestId":"...","fieldErrors":[{field,message}]}

export interface FieldError {
  field: string;
  message: string;
}

export class ApiError extends Error {
  readonly status: number; // HTTP 상태 (네트워크 실패는 0)
  readonly code: string; // 화면은 이 값으로 분기 (예: PROFILE_REQUIRED, INVALID_STATE)
  readonly requestId: string | null; // 오류 문의 시 서버 로그를 찾는 값
  readonly fieldErrors: FieldError[]; // 입력 검증 실패(400)일 때만 채워짐

  constructor(
    status: number,
    code: string,
    message: string,
    requestId: string | null = null,
    fieldErrors: FieldError[] = [],
  ) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.requestId = requestId;
    this.fieldErrors = fieldErrors;
  }
}
