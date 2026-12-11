package com.ragdesk.platform.account.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.dto.MemberView;
import com.ragdesk.platform.account.dto.ProfileRequest;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 같은 요청 두 개를 동시에 보내도 둘 다 성공하고 워크스페이스는 1개 (AC-37). 롤백되지 않으므로 직접 정리
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProfileServiceConcurrencyTest {

    @Autowired
    private ProfileService profileService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private Long memberId;

    @Test
    void doubleSubmitCreatesOneWorkspaceAndBothSucceed() throws Exception {
        memberId = memberRepository.save(Member.newClient("https://accounts.google.com",
            "pf-c-" + UUID.randomUUID(), "c@example.com", Instant.parse("2026-12-04T03:00:00Z"))).getId();
        LoginUser user = new LoginUser(memberId, Role.CLIENT);
        ProfileRequest request = new ProfileRequest("c@example.com", "동시고객", "010-1234-5678");

        CountDownLatch start = new CountDownLatch(1);
        Callable<MemberView> submit = () -> {
            start.await();                                   // 두 스레드를 같은 순간에 출발시킴
            return profileService.completeProfile(user, request);
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MemberView> a = pool.submit(submit);
            Future<MemberView> b = pool.submit(submit);
            start.countDown();

            MemberView first = a.get(10, TimeUnit.SECONDS);  // 둘 다 예외 없이 끝나야 함
            MemberView second = b.get(10, TimeUnit.SECONDS);

            assertThat(first.workspaceId()).isEqualTo(second.workspaceId());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspaces WHERE member_id = ?",
                Integer.class, memberId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @AfterEach
    void cleanUp() {
        if (memberId != null) {
            jdbc.update("DELETE FROM workspaces WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM members WHERE id = ?", memberId);
        }
    }

}
