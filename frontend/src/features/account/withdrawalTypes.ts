// API-02-08 탈퇴 조건 확인 응답 (#70). 서버 WithdrawalEligibilityView와 같은 모양, ID는 문자열
export type WithdrawalBlockerType =
  | 'OPEN_JOB' // 진행 중 제작 (refId = 작업 ID, botId = null)
  | 'OPEN_REFUND' // 진행 중 환불 (refId = 환불 요청 ID)
  | 'PENDING_CHARGE' // 결과가 확정되지 않은 충전 결제 (refId = 주문 ID)
  | 'REFUNDABLE_CHARGE' // 쓰지 않은 충전 건 (refId = 결제 ID)
  | 'SETTLEMENT_PENDING'; // 최초 환불로 종료된 챗봇의 남은 충전 토큰, 운영자 정산 대기 (refId = 결제 ID)

export interface WithdrawalBlocker {
  type: WithdrawalBlockerType;
  botId: string | null;
  refId: string;
}

// 합계는 서버가 보내지 않음 → 화면에서 basicTokens + paidTokens
export interface ForfeitSummary {
  basicTokens: number;
  paidTokens: number;
}

export interface WithdrawalEligibility {
  eligible: boolean;
  blockers: WithdrawalBlocker[];
  forfeitSummary: ForfeitSummary;
}
