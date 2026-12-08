package com.ragdesk.platform.support.service;

import com.ragdesk.platform.global.auth.LoginUser;

public interface RoomAssignmentService {

    /**
     * 업무 카드 조작에 필요한 상담방 담당 권한을 확인하고, 미배정 방을 선점한다.
     * 호출자의 쓰기 트랜잭션 안에서 호출해야 한다.
     * 업무 처리가 롤백되면 담당 배정과 조작 시각 갱신도 함께 롤백된다.
     */
    void claimForAction(LoginUser actor, Long roomId);
}
