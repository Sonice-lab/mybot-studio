package com.ragdesk.platform.chatbot.service;

import com.ragdesk.platform.chatbot.dto.QuestionSnapshot;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import java.util.List;

public interface ChatbotService {

    // 최초 제작 신청 때 후보 챗봇 생성 (#33).
    // 상태 PROVISIONING, 고객 목록에안 보임
    // 반환: 새 챗봇 ID
    Long createCandidateBot(Long workspaceId);

    // 최초 승인 (#46). ISSUED로 바꾸고 활성 지식·설정 연결, 수동 활성 켬
    // - 챗봇 없음          → CommonErrorCode.RESOURCE_NOT_FOUND (404)
    // - PROVISIONING 아님  → CommonErrorCode.INVALID_STATE (409)
    void activateVersion(Long botId, Long versionId, Long settingId);

    // 최초 환불 접수 시 true, 반려·철회 시 false (#31)
    // - 챗봇 없음 → RESOURCE_NOT_FOUND (404)
    // - REVOKED   → INVALID_STATE (409)
    void setRefundBlock(Long botId, boolean on);

    // 최초 환불 완료 (#31) · 제작 불가 환불 완료 (#69). REVOKED로 바꿈
    // - 챗봇 없음 → RESOURCE_NOT_FOUND (404)
    // - 운영 중(ISSUED)·승인 전(PROVISIONING)이 아님 → INVALID_STATE (409)
    void revoke(Long botId);

    // 챗봇의 워크스페이스 ID (#69 자동 등록 환불 결과 알림, #71). 잠그지 않음 (바뀌지 않는 값)
    // - 챗봇 없음 → RESOURCE_NOT_FOUND (404)
    Long findWorkspaceId(Long botId);

    // 회원 탈퇴 완료 (#70). 워크스페이스의 모든 챗봇을 ID 오름차순으로 잠그고 WITHDRAWN으로 바꿈 (다시 켤 수 없음)
    // - 호출자 트랜잭션 안에서만 호출 (없으면 IllegalTransactionStateException)
    // - 승인 전(PROVISIONING)·운영 중(ISSUED) → WITHDRAWN. 이미 REVOKED·WITHDRAWN이면 건너뜀 (두 번 불러도 안전)
    // - 챗봇이 하나도 없으면 아무것도 안 함
    // - 바뀐 뒤: findWidgetBot은 serviceAvailable=false, snapshotForQuestion은 BOT_UNAVAILABLE (설치 코드 차단)
    void deactivateAllForWithdrawal(Long workspaceId);

    // 챗봇 행 잠금 (#38 결제 확정, #46 최초 승인). 잠금 순서 bot → wallet → lot
    // - 호출자 트랜잭션 안에서만 호출 (없으면 IllegalTransactionStateException)
    // - 챗봇 없음 → RESOURCE_NOT_FOUND (404)
    void lockBot(Long botId);

    // 방문자 질문 (#49). lockBot 뒤 같은 트랜잭션에서 호출: 운영 가능한지 다시 보고 활성 지식·설정·문의처를 고정
    // - 호출자 트랜잭션 안에서만 호출 (없으면 IllegalTransactionStateException)
    // - 챗봇 없음                                         → RESOURCE_NOT_FOUND (404)
    // - 승인 전·꺼짐·환불 제한·종료, 활성 지식·설정 없음  → BOT_UNAVAILABLE (409)
    QuestionSnapshot snapshotForQuestion(Long botId);

    // 챗봇 소유권 확인 (#29 지갑·원장 조회, #28 충전 주문). 상태는 보지 않음
    // - 챗봇이 없거나 다른 워크스페이스 것 → RESOURCE_NOT_FOUND (404)
    // - 맞으면 아무것도 안 함
    void requireOwnedBot(Long botId, Long workspaceId);

    /**
     * #39 고객 결제 목록의 조회 범위를 제한할 챗봇 ID를 반환한다.
     *
     * 호출자는 인증된 고객의 워크스페이스 ID를 전달한다. 결제 이력 조회를 위해
     * 운영 상태와 관계없이 워크스페이스 소속 챗봇을 포함하며, 해당 챗봇이 없으면 빈 목록을 반환한다.
     */
    List<Long> findOwnedBotIds(Long workspaceId);

    // 호출자 트랜잭션에서 봇을 잠그고 충전 가능 상태를 확인한다.
    void lockChargeableBot(Long botId, Long workspaceId);

    // 위젯 조회 (#30). 공개 ID 하나로 위젯에 필요한 정보를 한 번에 조회
    // - 공개 ID 없음 → RESOURCE_NOT_FOUND (404)
    // - 승인 전·꺼짐·환불 제한·종료는 예외 없이 serviceAvailable=false
    WidgetBotView findWidgetBot(String publicId);
}
