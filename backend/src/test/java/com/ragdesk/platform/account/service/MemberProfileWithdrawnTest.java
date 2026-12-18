package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 탈퇴 회원 이름 숨김 (#70, #248 게시판 작성자 표시)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class MemberProfileWithdrawnTest {

    @Autowired private AccountService accountService;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void 탈퇴_완료_회원은_이름을_내보내지_않고_역할은_남긴다() {
        var active = TokenTestFixture.create(jdbc);
        var withdrawn = TokenTestFixture.create(jdbc);
        jdbc.update("UPDATE members SET name = 'Kim', status = 'WITHDRAWN' WHERE id = ?", withdrawn.memberId);
        jdbc.update("UPDATE members SET name = 'Lee' WHERE id = ?", active.memberId);

        var profiles = accountService.findMemberProfiles(List.of(active.memberId, withdrawn.memberId));

        assertThat(profiles.get(active.memberId)).isEqualTo(new MemberProfile("Lee", Role.CLIENT));
        assertThat(profiles.get(withdrawn.memberId)).isEqualTo(new MemberProfile(null, Role.CLIENT));
    }
}
