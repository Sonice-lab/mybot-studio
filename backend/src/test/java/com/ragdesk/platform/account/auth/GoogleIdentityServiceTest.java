package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GoogleIdentityServiceTest {

    private static final String ISSUER = "https://accounts.google.com";

    @Autowired GoogleIdentityService service;
    @Autowired MemberRepository memberRepository;
    @Autowired JdbcTemplate jdbcTemplate;

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM members WHERE issuer = ? AND subject LIKE 'gid-test-%'", ISSUER);
    }

    @Test
    void firstLoginCreatesClientWhoMustCompleteProfile() {
        long id = service.resolveMemberId(identity("gid-test-new", true));

        Member member = memberRepository.findById(id).orElseThrow();
        assertThat(member.getRole()).isEqualTo(Role.CLIENT);
        assertThat(member.getStatus()).isEqualTo(MemberStatus.PROFILE_REQUIRED);
        assertThat(member.getEmail()).isEqualTo("gid-test-new@example.com");
    }

    @Test
    void sameGoogleAccountReturnsSameMember() {
        long first = service.resolveMemberId(identity("gid-test-again", true));
        long second = service.resolveMemberId(identity("gid-test-again", true));

        assertThat(second).isEqualTo(first);
    }

    @Test
    void preRegisteredAdminIsFoundNotCreated() {
        // 팀장이 하는 운영자 사전 등록과 같은 형태
        jdbcTemplate.update("""
                INSERT INTO members (issuer, subject, email, name, role, status)
                VALUES (?, 'gid-test-admin', 'admin@example.com', '운영자', 'ADMIN', 'ACTIVE')
                """, ISSUER);

        long id = service.resolveMemberId(identity("gid-test-admin", true));

        assertThat(memberRepository.findById(id).orElseThrow().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void rejectsDisabledMember() {
        jdbcTemplate.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES (?, 'gid-test-disabled', 'disabled@example.com', 'CLIENT', 'DISABLED')
                """, ISSUER);

        assertThatThrownBy(() -> service.resolveMemberId(identity("gid-test-disabled", true)))
            .isInstanceOfSatisfying(LoginRejectedException.class,
                e -> assertThat(e.reason()).isEqualTo(LoginRejectedException.Reason.ACCOUNT_BLOCKED));
    }

    @Test
    void rejectsUnverifiedEmailWithoutCreatingMember() {
        assertThatThrownBy(() -> service.resolveMemberId(identity("gid-test-unverified", false)))
            .isInstanceOfSatisfying(LoginRejectedException.class,
                e -> assertThat(e.reason()).isEqualTo(LoginRejectedException.Reason.EMAIL_NOT_VERIFIED));
        assertThat(memberRepository.findByIssuerAndSubject(ISSUER, "gid-test-unverified")).isEmpty();
    }

    @Test
    void concurrentFirstLoginsResolveToOneMember() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return service.resolveMemberId(identity("gid-test-race", true));
                }));
            }
            ready.await();
            go.countDown();

            assertThat(results.get(0).get()).isEqualTo(results.get(1).get());
        } finally {
            pool.shutdown();
        }
    }

    private GoogleIdentity identity(String subject, boolean emailVerified) {
        return new GoogleIdentity(ISSUER, subject, subject + "@example.com", emailVerified);
    }

}
