package com.ragdesk.platform.account.entity;

// 회원 상태 (docs/erd.md 5장 상태 코드). members.status에 이름 그대로 저장
public enum MemberStatus {

    PROFILE_REQUIRED,      // 첫 로그인 후 필수정보 미입력 (고객만)
    ACTIVE,
    DISABLED,              // 운영 차단
    WITHDRAWAL_REQUESTED,  // P1: 탈퇴 신청, 완료 전까지 기존 업무는 허용
    WITHDRAWN;             // P1: 탈퇴 완료

    // 서비스를 이용할 수 있는 상태인지 (requireActiveMember의 기준)
    // PROFILE_REQUIRED는 여기서 false지만 오류 코드가 다르므로 호출하는 쪽에서 먼저 구분함
    public boolean canUseService() {
        return this == ACTIVE || this == WITHDRAWAL_REQUESTED;
    }

    // 로그인·토큰 갱신 허용: 정보 입력이 필요한 상태 + 서비스 이용 가능 상태
    public boolean canLogIn() {
        return this == PROFILE_REQUIRED || canUseService();
    }
}
