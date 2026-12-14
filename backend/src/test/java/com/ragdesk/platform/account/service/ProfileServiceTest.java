package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;

import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.account.dto.ProfileUpdateRequest;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.dto.MemberView;
import com.ragdesk.platform.account.dto.ProfileRequest;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.account.repository.WorkspaceRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ProfileServiceTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");
    private static final ProfileRequest REQUEST =
        new ProfileRequest("  new@example.com ", "테스트고객", "010-1234-5678");

    @Autowired
    private ProfileService profileService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void completesProfileAndCreatesWorkspace() {
        Member member = newClient("pf-1");

        MemberView view = profileService.completeProfile(new LoginUser(member.getId(), Role.CLIENT), REQUEST);

        assertThat(view.status()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(view.email()).isEqualTo("new@example.com"); // 앞뒤 공백 제거
        assertThat(view.id()).isEqualTo(String.valueOf(member.getId()));
        assertThat(view.workspaceId()).isEqualTo(
            String.valueOf(workspaceRepository.findByMemberId(member.getId()).orElseThrow().getId()));
    }

    @Test
    void secondCallKeepsSameWorkspaceAndChangesNothing() {
        Member member = newClient("pf-2");
        LoginUser user = new LoginUser(member.getId(), Role.CLIENT);

        MemberView first = profileService.completeProfile(user, REQUEST);
        MemberView second = profileService.completeProfile(user,
            new ProfileRequest("other@example.com", "다른이름", "010-9999-9999"));

        assertThat(second.workspaceId()).isEqualTo(first.workspaceId());
        assertThat(second.name()).isEqualTo("테스트고객"); // 이미 완료 → 바꾸지 않음 (수정은 P1)
        assertThat(workspaceCount(member.getId())).isEqualTo(1);
    }

    @Test
    void adminIsForbiddenAndGetsNoWorkspace() {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, role, status) "
                + "VALUES (?, ?, ?, ?, ?, 'ADMIN', 'ACTIVE')",
            Timestamp.from(T0), Timestamp.from(T0), "https://accounts.google.com", "pf-admin", "a@example.com");
        Long adminId = jdbc.queryForObject("SELECT id FROM members WHERE subject = 'pf-admin'", Long.class);

        assertThatThrownBy(() -> profileService.completeProfile(new LoginUser(adminId, Role.ADMIN), REQUEST))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
        assertThat(workspaceCount(adminId)).isZero();
    }

    private Member newClient(String subject) {
        return memberRepository.saveAndFlush(
            Member.newClient("https://accounts.google.com", subject, "g@example.com", T0));
    }

    private int workspaceCount(Long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM workspaces WHERE member_id = ?", Integer.class, memberId);
    }

    @Test
    void getMeWorksBeforeProfileIsComplete() {
        Member member = newClient("pf-me-1");

        MemberView view = profileService.getMe(new LoginUser(member.getId(), Role.CLIENT));

        assertThat(view.status()).isEqualTo(MemberStatus.PROFILE_REQUIRED); // 403이 아니라 200
        assertThat(view.workspaceId()).isNull();
    }

    @Test
    void getMeForbiddenForDisabledMember() {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, role, status) "
                + "VALUES (?, ?, ?, ?, ?, 'CLIENT', 'DISABLED')",
            Timestamp.from(T0), Timestamp.from(T0), "https://accounts.google.com", "pf-me-2", "d@example.com");
        Long id = jdbc.queryForObject("SELECT id FROM members WHERE subject = 'pf-me-2'", Long.class);

        assertThatThrownBy(() -> profileService.getMe(new LoginUser(id, Role.CLIENT)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }

    @Test
    void updatesOnlySentFieldsAfterProfileIsComplete() {
        Member member = newClient("pf-up-1");
        LoginUser user = new LoginUser(member.getId(), Role.CLIENT);
        profileService.completeProfile(user, REQUEST);

        MemberView view = profileService.updateProfile(user, new ProfileUpdateRequest(null, "  새이름 ", null));

        assertThat(view.name()).isEqualTo("새이름");            // 앞뒤 공백 제거
        assertThat(view.email()).isEqualTo("new@example.com"); // 안 보낸 칸은 그대로
        assertThat(view.phone()).isEqualTo("010-1234-5678");
        assertThat(view.workspaceId()).isNotNull();
    }

    @Test
    void updateBeforeProfileIsCompleteAsksForProfile() {
        Member member = newClient("pf-up-2");

        assertThatThrownBy(() -> profileService.updateProfile(
            new LoginUser(member.getId(), Role.CLIENT), new ProfileUpdateRequest(null, "새이름", null)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(AccountErrorCode.PROFILE_REQUIRED));
    }

    @Test
    void adminCannotUpdateProfile() {
        assertThatThrownBy(() -> profileService.updateProfile(
            new LoginUser(1L, Role.ADMIN), new ProfileUpdateRequest(null, "새이름", null)))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
    }
}
