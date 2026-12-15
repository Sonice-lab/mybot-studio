package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.repository.MemberAuthSessionRepository;
import com.ragdesk.platform.account.repository.MemberRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// #66 회전을 진짜 MySQL로 확인. 동시성 확인이라 테스트에 @Transactional을 붙이지 않음 (스레드마다 각자 트랜잭션·커밋)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenRefreshRotationTest {

    @Autowired TokenRefreshService refreshService;
    @Autowired LoginSessionService loginSessionService;
    @Autowired MemberRepository memberRepository;
    @Autowired MemberAuthSessionRepository sessionRepository;

    private Long memberId;

    @BeforeEach
    void setUp() {
        memberId = memberRepository.save(Member.newClient(
            "https://accounts.google.com", "refresh-rotation-sub", "rotation@example.com", Instant.now())).getId();
    }

    @AfterEach
    void tearDown() {
        sessionRepository.deleteById(memberId);
        memberRepository.deleteById(memberId);
    }

    @Test
    void oldTokenIsRejectedAfterRotationAndNewTokenWorks() {
        String first = loginSessionService.start(memberId).refreshToken();

        String second = refreshService.refresh(first).session().refreshToken();

        expectUnauthenticated(first);
        assertThat(refreshService.refresh(second).accessToken().accessToken()).isNotBlank();
    }

    @Test
    void sameTokenAtOnceSucceedsOnlyOnceAndWinnerSessionStillWorks() throws Exception {
        String token = loginSessionService.start(memberId).refreshToken();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Optional<String>> outcomes = new ArrayList<>();
        try {
            List<Future<Optional<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return tryRefresh(token);
                }));
            }
            ready.await();
            go.countDown();
            for (Future<Optional<String>> future : futures) {
                outcomes.add(future.get());
            }
        } finally {
            pool.shutdown();
        }

        // 잠금 읽기가 없으면(스냅샷·영속성 컨텍스트의 옛 해시) 둘 다 성공 → 여기서 실패
        List<String> winners = outcomes.stream().flatMap(Optional::stream).toList();
        assertThat(winners).hasSize(1);
        // 진 요청이 승자 세션을 폐기하지 않았는지: 승자의 새 토큰으로 다시 갱신 가능
        assertThat(refreshService.refresh(winners.get(0)).accessToken().accessToken()).isNotBlank();
    }

    private Optional<String> tryRefresh(String token) {
        try {
            return Optional.of(refreshService.refresh(token).session().refreshToken());
        } catch (BusinessException e) {
            assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED);
            return Optional.empty();
        }
    }

    private void expectUnauthenticated(String token) {
        assertThatThrownBy(() -> refreshService.refresh(token))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }

}
