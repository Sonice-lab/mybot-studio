package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.Workspace;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.account.repository.WorkspaceRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 계약 표의 실패 규칙을 실제 DB로 하나씩 확인 (AccountService 인터페이스로 주입 = 다른 모듈이 쓰는 방식 그대로)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class AccountServiceImplTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");
    private static final String GOOGLE = "https://accounts.google.com";

    @Autowired
    private AccountService accountService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unknownMemberIsUnauthenticated() {
        expectCode(() -> accountService.requireActiveMember(new LoginUser(-1L, Role.CLIENT)),
            CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void roleInTokenMustMatchDatabase() {
        Member client = activeClientWithWorkspace("svc-1");

        // 고객 ID로 운영자인 척 → 운영자 권한을 얻지 못함
        expectCode(() -> accountService.requireActiveAdmin(new LoginUser(client.getId(), Role.ADMIN)),
            CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    void clientWithoutProfileGetsProfileRequired() {
        Member member = memberRepository.saveAndFlush(Member.newClient(GOOGLE, "svc-2", "p@example.com", T0));
        LoginUser user = new LoginUser(member.getId(), Role.CLIENT);

        expectCode(() -> accountService.requireActiveMember(user), AccountErrorCode.PROFILE_REQUIRED);
        expectCode(() -> accountService.requireWorkspace(user), AccountErrorCode.PROFILE_REQUIRED);
    }

    @Test
    void activeClientGetsOwnWorkspaceOnly() {
        Member me = activeClientWithWorkspace("svc-3");
        Member other = activeClientWithWorkspace("svc-4");

        Long mine = accountService.requireWorkspace(new LoginUser(me.getId(), Role.CLIENT));

        assertThat(mine).isEqualTo(workspaceRepository.findByMemberId(me.getId()).orElseThrow().getId());
        assertThat(mine).isNotEqualTo(workspaceRepository.findByMemberId(other.getId()).orElseThrow().getId());
    }

    @Test
    void disabledMemberIsForbidden() {
        Long id = insertMember("svc-5", Role.CLIENT, "DISABLED");

        expectCode(() -> accountService.requireActiveMember(new LoginUser(id, Role.CLIENT)),
            CommonErrorCode.FORBIDDEN);
    }

    @Test
    void adminCannotRequireWorkspace() {
        Long adminId = insertMember("svc-6", Role.ADMIN, "ACTIVE");

        expectCode(() -> accountService.requireWorkspace(new LoginUser(adminId, Role.ADMIN)),
            CommonErrorCode.FORBIDDEN);
    }

    @Test
    void requireActiveAdminChecksRoleAndStatus() {
        Long activeAdmin = insertMember("svc-7", Role.ADMIN, "ACTIVE");
        Long disabledAdmin = insertMember("svc-8", Role.ADMIN, "DISABLED");
        Member client = activeClientWithWorkspace("svc-9");

        accountService.requireActiveAdmin(new LoginUser(activeAdmin, Role.ADMIN)); // 통과
        expectCode(() -> accountService.requireActiveAdmin(new LoginUser(disabledAdmin, Role.ADMIN)),
            CommonErrorCode.FORBIDDEN);
        expectCode(() -> accountService.requireActiveAdmin(new LoginUser(client.getId(), Role.CLIENT)),
            CommonErrorCode.FORBIDDEN);
    }

    @Test
    void lockWorkspaceNotFound() {
        expectCode(() -> accountService.lockWorkspace(-1L), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // 이 테스트만 트랜잭션 없이 실행
    void lockWorkspaceOutsideTransactionFailsFast() {
        assertThatThrownBy(() -> accountService.lockWorkspace(1L))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void newWorkAllowedForActiveMember() {
        Member client = activeClientWithWorkspace("new-1");

        accountService.requireNewWorkAllowed(new LoginUser(client.getId(), Role.CLIENT)); // 예외 없음
    }

    @Test
    void newWorkBlockedAfterWithdrawalRequest() {
        Long requested = insertMember("new-2", Role.CLIENT, "WITHDRAWAL_REQUESTED");
        Long withdrawn = insertMember("new-3", Role.CLIENT, "WITHDRAWN");

        expectCode(() -> accountService.requireNewWorkAllowed(new LoginUser(requested, Role.CLIENT)),
            AccountErrorCode.WITHDRAWAL_REQUESTED);
        expectCode(() -> accountService.requireNewWorkAllowed(new LoginUser(withdrawn, Role.CLIENT)),
            AccountErrorCode.WITHDRAWAL_REQUESTED);
    }

    @Test
    void newWorkCheckForUnknownMemberIsUnauthenticated() {
        expectCode(() -> accountService.requireNewWorkAllowed(new LoginUser(-1L, Role.CLIENT)),
            CommonErrorCode.UNAUTHENTICATED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // 이 테스트만 트랜잭션 없이 실행
    void newWorkCheckOutsideTransactionFailsFast() {
        assertThatThrownBy(() -> accountService.requireNewWorkAllowed(new LoginUser(1L, Role.CLIENT)))
            .isInstanceOf(IllegalTransactionStateException.class);
    }

    private Member activeClientWithWorkspace(String subject) {
        Member member = Member.newClient(GOOGLE, subject, "c@example.com", T0);
        member.completeProfile("c@example.com", "테스트고객", "010-0000-0000", T0);
        memberRepository.saveAndFlush(member);
        workspaceRepository.saveAndFlush(Workspace.createFor(member, T0));
        return member;
    }

    // 운영자·비활성 회원은 엔티티 메서드로 만들 수 없으므로 운영 방식(직접 등록)처럼 SQL로 넣음
    private Long insertMember(String subject, Role role, String status) {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, role, status) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
            Timestamp.from(T0), Timestamp.from(T0), GOOGLE, subject, "x@example.com", role.name(), status);
        return jdbc.queryForObject("SELECT id FROM members WHERE issuer = ? AND subject = ?",
            Long.class, GOOGLE, subject);
    }

    private static void expectCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    @Test
    void findActiveAdminIdsReturnsOnlyActiveAdminsInIdOrder() {
        Long admin1 = insertMember("adm-1", Role.ADMIN, "ACTIVE");
        Long admin2 = insertMember("adm-2", Role.ADMIN, "ACTIVE");
        Long disabledAdmin = insertMember("adm-3", Role.ADMIN, "DISABLED");
        Member client = activeClientWithWorkspace("adm-4");

        List<Long> ids = accountService.findActiveAdminIds();

        assertThat(ids).contains(admin1, admin2)
            .doesNotContain(disabledAdmin, client.getId())
            .isSorted();
    }

    @Test
    void findAdminNamesReturnsActiveAndDisabledAdminsButExcludesNonAdmins() {
        Long activeAdmin = insertMember("name-admin-active", Role.ADMIN, "ACTIVE");
        Long disabledAdmin = insertMember("name-admin-disabled", Role.ADMIN, "DISABLED");
        Long clientId = insertMember("name-client", Role.CLIENT, "ACTIVE");

        jdbc.update("UPDATE members SET name = ? WHERE id = ?", "운영자 A", activeAdmin);
        jdbc.update("UPDATE members SET name = ? WHERE id = ?", "운영자 B", disabledAdmin);

        var names = accountService.findAdminNames(
            List.of(activeAdmin, disabledAdmin, clientId, Long.MAX_VALUE)
        );

        assertThat(names)
            .hasSize(2)
            .containsEntry(activeAdmin, "운영자 A")
            .containsEntry(disabledAdmin, "운영자 B")
            .doesNotContainKeys(clientId, Long.MAX_VALUE);
    }

    @Test
    void findMemberProfilesReturnsNameAndRoleOfClientsAndAdminsWithoutCheckingStatus() {
        Long admin = insertMember("prof-admin", Role.ADMIN, "ACTIVE");
        Long disabledClient = insertMember("prof-client", Role.CLIENT, "DISABLED");
        jdbc.update("UPDATE members SET name = ? WHERE id = ?", "운영자 A", admin);

        var profiles = accountService.findMemberProfiles(List.of(admin, disabledClient, Long.MAX_VALUE));

        assertThat(profiles)
            .hasSize(2)
            .containsEntry(admin, new MemberProfile("운영자 A", Role.ADMIN))
            .containsEntry(disabledClient, new MemberProfile(null, Role.CLIENT))
            .doesNotContainKey(Long.MAX_VALUE);
    }

    @Test
    void findMemberProfilesWithNoIdsReturnsEmptyMap() {
        assertThat(accountService.findMemberProfiles(List.of())).isEmpty();
    }

}
