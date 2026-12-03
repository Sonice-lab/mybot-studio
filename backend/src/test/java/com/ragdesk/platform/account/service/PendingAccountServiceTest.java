package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.Test;

// 구현 전 임시 빈은 어떤 입력에도 통과시키지 않아야 함 (fail-closed)
class PendingAccountServiceTest {

    private final PendingAccountService service = new PendingAccountService();
    private final LoginUser client = new LoginUser(1L, Role.CLIENT);
    private final LoginUser admin = new LoginUser(2L, Role.ADMIN);

    @Test
    void requireActiveMemberNeverPasses() {
        assertThatThrownBy(() -> service.requireActiveMember(client))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessage(PendingAccountService.NOT_IMPLEMENTED);
    }

    @Test
    void requireWorkspaceNeverReturnsAnId() {
        assertThatThrownBy(() -> service.requireWorkspace(client))
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void requireActiveAdminRejectsEvenAdmin() {
        assertThatThrownBy(() -> service.requireActiveAdmin(admin))
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void lockWorkspaceNeverPasses() {
        assertThatThrownBy(() -> service.lockWorkspace(1L))
            .isInstanceOf(UnsupportedOperationException.class);
    }

}
