package com.ragdesk.platform.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// application-local.yml과 같은 위치로 Flyway를 돌려, 시드 회원이 계약 기준으로 바로 쓸 수 있는지 확인
// 설정이 달라 새 컨텍스트 = 새 MySQL 컨테이너 (다른 테스트 데이터와 섞이지 않음, 대신 조금 느림)
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/seed/local")
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LocalSeedTest {

    @Autowired
    private AccountService accountService;

    @Test
    void seedMembersWorkWithDevLogin() {
        assertThat(accountService.requireWorkspace(new LoginUser(1L, Role.CLIENT))).isEqualTo(1L);
        assertThat(accountService.requireWorkspace(new LoginUser(2L, Role.CLIENT))).isEqualTo(2L);
        accountService.requireActiveAdmin(new LoginUser(3L, Role.ADMIN));
        accountService.requireActiveAdmin(new LoginUser(4L, Role.ADMIN));
        assertThat(accountService.findActiveAdminIds()).contains(3L, 4L);

        assertThatThrownBy(() -> accountService.requireActiveMember(new LoginUser(5L, Role.CLIENT)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AccountErrorCode.PROFILE_REQUIRED));
    }

}
