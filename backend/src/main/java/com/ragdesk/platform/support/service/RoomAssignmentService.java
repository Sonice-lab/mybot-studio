package com.ragdesk.platform.support.service;

import com.ragdesk.platform.global.auth.LoginUser;

public interface RoomAssignmentService {

    /**
     * 상담방 담당 권한 확인 및 미배정 방 선점
     * 업무 상태 변경 전, 호출자의 쓰기 트랜잭션 안에서 호출
     * 다른 담당자가 있으면 409, 상담방이 없으면 404
     * 업무 롤백 시 담당 배정과 조작 시각도 함께 롤백
     */
    void claimForAction(LoginUser actor, Long roomId);
}
