package com.ragdesk.platform.token.dto;

// API-06-09 응답 (API 명세 14장 WalletView)
// available: 실제 사용 가능 = 지갑 가용 - 환불 잠긴 묶음의 가용 (DB wallet.available은 잠금분 포함)
public record WalletView(long available, long reserved, long refundLocked,
                         long basicAvailable, long paidAvailable) {

    // 지갑이 아직 없는 챗봇 (최초 승인 전)
    public static final WalletView EMPTY = new WalletView(0, 0, 0, 0, 0);
}
