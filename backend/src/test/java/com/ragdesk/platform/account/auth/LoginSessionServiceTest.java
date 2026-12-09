package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LoginSessionServiceTest {

    @Autowired LoginSessionService service;
    @Autowired MemberRepository memberRepository;
    @Autowired MemberAuthSessionRepository sessionRepository;
    @Autowired AuthProperties properties;

    private Long memberId;

    @BeforeEach
    void setUp() {
        Member member = memberRepository.save(Member.newClient(
            "https://accounts.google.com", "login-test-sub", "login@example.com", Instant.now()));
        memberId = member.getId();
    }

    @AfterEach
    void tearDown() {
        sessionRepository.deleteById(memberId);
        memberRepository.deleteById(memberId);
    }

    @Test
    void firstLoginStoresOnlyHashOfRefreshToken() {
        LoginSession login = service.start(memberId);

        MemberAuthSession saved = sessionRepository
            .findByRefreshTokenHash(RefreshTokenCodec.hash(login.refreshToken()))
            .orElseThrow();
        assertThat(saved.getId()).isEqualTo(memberId);
        assertThat(Duration.between(saved.getCreatedAt(), saved.getExpiresAt()))
            .isEqualTo(properties.refreshAbsoluteTtl());
    }

    @Test
    void secondLoginReplacesSessionAndOldTokenIsGone() {
        LoginSession first = service.start(memberId);
        LoginSession second = service.start(memberId);

        assertThat(sessionRepository.findByRefreshTokenHash(RefreshTokenCodec.hash(first.refreshToken())))
            .isEmpty();
        assertThat(sessionRepository.findByRefreshTokenHash(RefreshTokenCodec.hash(second.refreshToken())))
            .isPresent();
        assertThat(sessionRepository.count()).isEqualTo(1);
    }

    @Test
    void concurrentFirstLoginsBothSucceedWithOneSession() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<LoginSession>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return service.start(memberId);
                }));
            }
            ready.await();
            go.countDown();

            // 잠금이 없으면 한쪽이 PK 충돌로 예외 → get()이 ExecutionException을 던져 테스트 실패
            for (Future<LoginSession> result : results) {
                assertThat(result.get()).isNotNull();
            }
        } finally {
            pool.shutdown();
        }
        assertThat(sessionRepository.count()).isEqualTo(1);
    }

}
