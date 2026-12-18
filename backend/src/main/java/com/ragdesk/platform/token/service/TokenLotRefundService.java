package com.ragdesk.platform.token.service;

import java.time.Instant;
import java.util.List;

import com.ragdesk.platform.token.entity.TokenLot;

// 환불용 묶음 계약 (#67 → 환불 확장 #69에서 사용)
// - 반드시 호출자 @Transactional 안에서 (MANDATORY): 환불 요청 저장과 잠금이 같이 커밋·롤백되도록
// - 잠금 순서: 호출자가 챗봇을 먼저 잠금(ChatbotService.lockBot) → 여기서 지갑 → 묶음
// - 잠금·해제는 수량과 원장을 바꾸지 않음 (지갑 available은 잠긴 수량을 포함, ERD 7.3)
// - 어느 묶음을 잠글지는 호출자가 findPaidLots 결과를 보고 정함
public interface TokenLotRefundService {

    // 챗봇의 유료 묶음 전체 (오래된 순, 잠가서 읽음). 지갑이 없으면 빈 목록
    List<PaidLot> findPaidLots(long botId);

    // 환불 처리 중인 묶음 잠금 → 예약에 쓰이지 않음. 이미 잠겨 있으면 아무것도 안 함
    // 그 챗봇 지갑의 묶음이 아니면 IllegalArgumentException
    void lockLot(long botId, long lotId);

    // 환불 반려·취소 시 해제. 잠겨 있지 않으면 아무것도 안 함
    void unlockLot(long botId, long lotId);

    // 기본 묶음의 남은 가용 수량을 회수 (최초 환불 성공 등, AC-47c). 회수한 수량을 돌려줌
    // 지갑 가용도 같이 줄이고 원장에 RECOVER 기록. 예약 중인 수량은 회수하지 않음 (호출 전에 예약을 정리할 것)
    // 지갑이 없거나 남은 게 없으면 0 → 두 번 불러도 안전
    int recoverBasic(long botId);

    // 일반 토큰 환불 성공 (#69): 그 유료 묶음의 남은 가용 수량을 회수. 회수한 수량을 돌려줌
    // 지갑 가용도 같이 줄이고 원장에 RECOVER 기록. 남은 게 없으면 0 → 두 번 불러도 안전
    // 그 챗봇 지갑의 묶음이 아니면 IllegalArgumentException
    int recoverLot(long botId, long lotId);

    // 환불 금액 계산에 필요한 묶음 정보 (결제 ID로 PG 환불 대상 결제를 찾음)
    record PaidLot(long lotId, long paymentId, int initialQty, int available, int reserved, int used,
                   boolean refundLocked, Instant createdAt) {

        static PaidLot from(TokenLot lot) {
            return new PaidLot(lot.getId(), lot.getPaymentId(), lot.getInitialQty(), lot.getAvailable(),
                lot.getReserved(), lot.getUsed(), lot.isRefundLocked(), lot.getCreatedAt());
        }
    }

}
