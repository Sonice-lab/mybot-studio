// 토큰 화면에서 쓰는 서버 응답 모양 (API 명세 14장 WalletView·LedgerView)

// API-06-09. available = 실제 사용 가능 (환불 진행 중인 충전분 제외)
export interface WalletView {
  available: number;
  reserved: number;
  refundLocked: number;
  basicAvailable: number;
  paidAvailable: number;
}

export type LedgerType =
  | 'BASIC_GRANT'
  | 'PURCHASE_GRANT'
  | 'RESERVE'
  | 'CONFIRM'
  | 'RETURN'
  | 'RECOVER'
  | 'FORFEIT';

// API-06-10 목록 항목. ID는 문자열 (BIGINT 정밀도 보호)
// type: 나중에 종류가 늘어도 화면이 깨지지 않게 string도 허용
export interface LedgerView {
  id: string;
  type: LedgerType | (string & {});
  quantity: number;
  lotId: string;
  createdAt: string; // ISO-8601 UTC
}

export interface LedgerPage {
  items: LedgerView[];
  nextCursor: string | null;
}

// #71 일별 사용량. 날짜는 KST 달력 날짜(YYYY-MM-DD), 사용량은 확정 차감 기준. 사용이 없던 날도 0으로 옴
export interface DailyUsage {
  date: string;
  used: number;
}

export interface TokenUsageView {
  from: string;
  to: string;
  total: number;
  days: DailyUsage[];
}
