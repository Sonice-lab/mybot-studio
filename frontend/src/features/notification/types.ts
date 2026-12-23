// 알림 화면에서 쓰는 서버 응답 모양 (백엔드 notification/dto, API-09-01 ~ 09-03)
// enum은 tsconfig의 erasableSyntaxOnly 때문에 쓰지 않고 문자열 유니언 타입으로 정의

// 백엔드 notification/service/NotificationType (#92 계약)
export type NotificationType =
  | 'PRODUCTION_REQUESTED'
  | 'SUBMISSION_COMPLETED'
  | 'GENERATION_FAILED'
  | 'AUTO_TEST_FAILED'
  | 'REFUND_REQUESTED'
  | 'PAYMENT_RECEIVED'
  | 'INSPECTION_READY'
  | 'SUBMISSION_REQUESTED'
  | 'REVISION_REQUESTED'
  | 'QUOTE_OFFERED'
  | 'PAYMENT_COMPLETED'
  | 'PRODUCTION_COMPLETED'
  | 'TOKEN_LOW'
  | 'TOKEN_EMPTY'
  | 'REFUND_RESULT';

// 백엔드 notification/service/NotificationTargetType. P1 화면 이동(#84)에서 사용
export type NotificationResourceType =
  'PRODUCTION_JOB' | 'QUOTE' | 'PAYMENT' | 'BOT' | 'REFUND_REQUEST';

// 알림 1건 (백엔드 NotificationView)
// - title은 서버가 주지 않음: type으로 화면 제목을 정함 (2026-12-08 결정)
// - message = DB summary
// - ID는 문자열 그대로 (BIGINT 정밀도 보호, Number 변환 금지)
// - readAt이 null이면 미확인
// - 나중에 종류가 늘어도 화면이 깨지지 않게 type·resourceType은 string도 허용
export interface NotificationView {
  id: string;
  type: NotificationType | (string & {});
  message: string;
  resourceType: NotificationResourceType | (string & {});
  resourceId: string;
  createdAt: string; // ISO-8601 UTC
  readAt: string | null; // ISO-8601 UTC
}

// API-09-01. 기본 30건, 최대 100건. nextCursor가 null이면 마지막 페이지
export interface NotificationListView {
  items: NotificationView[];
  nextCursor: string | null;
  unreadCount: number;
}

// API-09-02
export interface UnreadCountView {
  count: number;
}
