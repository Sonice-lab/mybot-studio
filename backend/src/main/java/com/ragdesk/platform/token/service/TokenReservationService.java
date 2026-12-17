package com.ragdesk.platform.token.service;

import java.time.Instant;

// 토큰 예약·정산 계약 (#29) — 부르는 곳: #49 방문자 질문 처리
// 상세설계 10장 (reserve -1/+1, confirm 0/-1/used+1, return +1/-1), ERD 7.3
//
// 호출 조건 (부르는 쪽이 지킬 것)
//   1) 부르는 쪽의 트랜잭션 안에서만 호출 (없으면 IllegalTransactionStateException)
//      → 예약·정산과 질문 결과(question_outcomes) 기록이 함께 커밋되거나 함께 롤백됨
//   2) 호출 전에 chatbotService.lockBot(botId)로 챗봇 행을 잠근 상태 (잠금 순서 bot → wallet → lot → reservation)
//      → 같은 챗봇의 동시 질문이 차례로 처리되어 마지막 1개를 두 요청이 같이 쓰지 못함
//   3) AI 호출은 트랜잭션 밖에서 (예약 커밋 → AI 호출 → 새 트랜잭션에서 정산)
//
// 여기서 검사하지 않는 것 (부르는 쪽 #49가 잠금 아래에서 검사)
//   - question_outcomes에 같은 requestKey가 있는지 (예약 테이블 중복만 여기서 확인)
//   - 운영 가능 상태 (최초 승인, 수동 비활성, 환불 차단)
//
// 부족·중복은 예외가 아니라 반환값
//   → 참여 중인 트랜잭션에서 예외가 나면 catch해도 rollback-only가 되어
//     같은 트랜잭션의 INSUFFICIENT_TOKEN 결과 기록이 커밋되지 않기 때문
//
// 묶음 선택: 기본 먼저, 유료는 오래된 순(생성 시각, id), 환불 잠금 묶음 제외 (#67). 만료 회수와 늦은 확정은 RESERVED일 때만 바뀌어 한쪽만 성공
public interface TokenReservationService {

    // 질문 1건에 토큰 1개 예약 (만료 90초)
    // knowledgeVersionId·settingId: 지금 활성인 지식 버전·설정 ID (예약에 고정, 답변 중 설정이 바뀌어도 이 값 사용)
    ReserveResult reserve(long botId, String requestKey, long knowledgeVersionId, long settingId);

    // 예약 정산. CONFIRM이면 1개 차감, RETURN이면 지갑으로 반환
    // - 예약이 RESERVED가 아니면(이미 정산됨) 아무것도 바꾸지 않고 false → 늦게 온 결과는 버림
    // - 예약 없음 → IllegalArgumentException (부르는 쪽 버그)
    boolean settle(long reservationId, Settlement settlement);

    sealed interface ReserveResult {

        // 예약 성공. expiresAt이 지나면 회수 대상
        record Reserved(long reservationId, Instant expiresAt) implements ReserveResult {}

        // 잔액 부족 → 부르는 쪽이 같은 트랜잭션에서 INSUFFICIENT_TOKEN 결과 기록
        record Insufficient() implements ReserveResult {}

        // 같은 botId+requestKey 예약이 이미 있음. 새로 예약하지 않음 (재차감 금지)
        // inProgress: true면 아직 RESERVED → 409 QUESTION_IN_PROGRESS, false면 409 QUESTION_ALREADY_PROCESSED
        record Duplicate(boolean inProgress) implements ReserveResult {}
    }

    enum Settlement {
        CONFIRM, // ANSWERED (정상 답변)
        RETURN   // FALLBACK, ERROR, 시간 초과
    }
}
