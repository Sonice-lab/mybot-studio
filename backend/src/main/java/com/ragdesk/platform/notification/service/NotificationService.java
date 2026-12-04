package com.ragdesk.platform.notification.service;

// 공통 규칙
// - 반드시 부르는 쪽의 @Transactional 안에서 호출 (업무가 롤백되면 알림도 남지 않음)
// - 같은 받는 사람 + 같은 eventKey로 다시 불러도 1건만 남고 예외를 던지지 않음 (재시도·중복 웹훅에 안전)
// - eventKey: 그 업무에서 한 번만 생기는 값으로 만듦. 최대 160자
//     예) "QUOTE_OFFERED:quote:15", "PAYMENT_COMPLETED:payment:42", "GENERATION_FAILED:run:7"
//          15번 견적의 견적 안내    ,    42번 결제의 결제 완료          ,  7번 생성 실행의 실패
// 같은 사건이 정상적으로 여러 번 일어날 경우(보완 요청, 재생성 실패 등) 회차마다 다른 ID를 넣을 것
// - summary: 화면에 보일 한 줄 문구. 최대 500자, 개인정보·비밀값 금지
public interface NotificationService {

    // 특정 회원 1명에게 알림 1건 (주로 고객 대상)
    // memberId: 받는 회원 ID (다른 모듈 엔티티 대신 ID로 전달)
    void recordOnce(Long memberId, String eventKey, NotificationType type,
                    NotificationTarget target, String summary);

    // 활성 운영자 전원에게 같은 알림 1건씩 (운영자 대상)
    // 운영자마다 같은 eventKey를 쓰며, 운영자별로 1건만 남음
    // 활성 운영자 목록은 구현(#24)에서 account 모듈 계약(#26)으로 조회함
    void recordOnceForActiveAdmins(String eventKey, NotificationType type,
                                   NotificationTarget target, String summary);

}
