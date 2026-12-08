package com.ragdesk.platform.support.service;

import com.ragdesk.platform.global.auth.LoginUser;

// #41 담당자 선점 계약 (규격: 이수현, #34 댓글 합의)
// 호출자 트랜잭션 안에서, roomId를 얻은 뒤 실제 수정 전에 호출
// - 미배정 방 → 조작한 운영자를 담당자로 지정 / 본인 담당 방 → 계속 진행
// - 다른 운영자 담당 중 → 409 ROOM_ASSIGNED_TO_OTHER
// - 방 없음 → RESOURCE_NOT_FOUND (404)
// - 호출자 트랜잭션이 롤백되면 담당 배정·조작 시각 갱신도 함께 롤백
public interface RoomAssignmentService {

    void claimForAction(LoginUser actor, Long roomId);
}
