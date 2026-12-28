// 환불 화면에서 쓰는 서버 응답 모양 (API 명세 14장 RefundView·RefundItemView)
// 상태·유형은 ERD 값 전부. 나중에 값이 늘어도 화면이 깨지지 않게 string도 허용

export type RefundStatus =
  | 'REQUESTED'
  | 'APPROVED'
  | 'PROCESSING'
  | 'UNKNOWN'
  | 'PARTIAL'
  | 'FAILED'
  | 'COMPLETED'
  | 'REJECTED'
  | 'CANCELED'
  | 'WITHDRAWN';

export type RefundKind =
  'INITIAL' | 'REPLACEMENT' | 'GENERAL_TOKEN' | 'LATE_PAYMENT';

export type RefundItemStatus =
  'READY' | 'PROCESSING' | 'UNKNOWN' | 'FAILED' | 'SUCCEEDED';

// 서버가 계산한 "지금 누를 수 있는 버튼". 화면은 이 값에 있는 버튼만 보여 줌
export type RefundAction = 'APPROVE' | 'REJECT' | 'CANCEL';

// ID는 문자열 (BIGINT 정밀도 보호), 금액은 원 단위 정수
export interface RefundItemView {
  id: string;
  paymentId: string;
  amount: number;
  status: RefundItemStatus | (string & {});
  retryable: boolean; // 운영자가 지금 재시도할 수 있는 항목 (#69, 서버가 판단)
}

export interface RefundView {
  id: string;
  botId: string;
  kind: RefundKind | (string & {});
  status: RefundStatus | (string & {});
  reason: string;
  requestedAt: string; // ISO-8601 UTC
  estimatedAmount: number;
  finalAmount: number | null; // 완료 전 null
  pgStartedAt: string | null; // 환불 실행 시작 전 null
  settlementHold: boolean; // 승인된 최초 환불이 예약 중인 토큰 등으로 실행을 미루는 중 (#69)
  items: RefundItemView[];
  allowedActions: (RefundAction | (string & {}))[];
}

// API-07-02 목록
export interface RefundPage {
  items: RefundView[];
  nextCursor: string | null;
}

// GET /payments/{id} (#39 PaymentView)에서 환불 신청 폼이 쓰는 값만
export interface RefundTargetPayment {
  refundRequestId: string | null;
  id: string;
  kind: 'PRODUCTION' | 'TOKEN';
  productName: string;
  amount: number;
  refundEligible: boolean;
  refundIneligibleReason: string | null;
}
