package com.ragdesk.platform.account.dto;

import java.util.List;

// API-02-08 응답: 탈퇴를 완료할 수 있는지, 막는 조건, 포기할 토큰. ID는 문자열 (팀 규칙)
public record WithdrawalEligibilityView(boolean eligible, List<Blocker> blockers, ForfeitSummary forfeitSummary) {

    // type: OPEN_JOB(진행 중 제작) · OPEN_REFUND(진행 중 환불) · PENDING_CHARGE(결과 미확정 충전)
    //       · REFUNDABLE_CHARGE(환불 가능한 충전 건) · SETTLEMENT_PENDING(최초 환불 정산 대기)
    // botId: OPEN_JOB은 null
    // refId: 작업 ID · 환불 요청 ID · 주문 ID · 결제 ID · 결제 ID (화면의 이동 링크용)
    public record Blocker(String type, String botId, String refId) {}

    // 탈퇴 시 포기하는 남은 토큰 (환불 불가분). 예약 중인 토큰은 곧 확정·반환되므로 포함하지 않음
    public record ForfeitSummary(long basicTokens, long paidTokens) {

        public long totalTokens() {
            return basicTokens + paidTokens;
        }
    }
}
