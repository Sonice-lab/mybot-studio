package com.ragdesk.platform.account.service;

import com.ragdesk.platform.global.auth.LoginUser;
import org.springframework.stereotype.Service;

// AccountService 구현 전 임시 빈 — #22 테이블 머지 후 #26 실제 구현으로 교체하며 이 파일은 삭제합니다
// 목적: 다른 모듈이 main 코드에서 AccountService를 주입해도 애플리케이션이 기동되게 함
// 모든 메서드는 통과시키지 않고 실패합니다 (권한 검사를 임시로 통과시키면 운영에 남았을 때 보안 구멍이 됨)
// 테스트에서는 이 빈 대신 각자 src/test의 가짜 구현이나 @MockitoBean을 쓰세요
@Service
class PendingAccountService implements AccountService {

    static final String NOT_IMPLEMENTED = "AccountService는 아직 구현 전입니다 (#26). 테스트에서는 가짜 구현을 사용하세요.";

    @Override
    public void requireActiveMember(LoginUser loginUser) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public Long requireWorkspace(LoginUser loginUser) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void requireActiveAdmin(LoginUser loginUser) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

    @Override
    public void lockWorkspace(Long workspaceId) {
        throw new UnsupportedOperationException(NOT_IMPLEMENTED);
    }

}
