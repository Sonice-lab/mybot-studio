package com.ragdesk.platform.account.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.Workspace;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

// 실제 MySQL에서 두 트랜잭션을 동시에 돌려 FOR UPDATE 대기를 확인 (롤백되지 않으므로 직접 정리)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class WorkspaceLockTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private TransactionTemplate tx;

    private Long memberId;
    private Long workspaceId;

    @Test
    void secondLockWaitsUntilFirstTransactionEnds() throws Exception {
        Member member = memberRepository.save(Member.newClient(
            "https://accounts.google.com", "lock-" + UUID.randomUUID(), "lock@example.com", T0));
        memberId = member.getId();
        workspaceId = workspaceRepository.save(Workspace.createFor(member, T0)).getId();

        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // 트랜잭션 A: 잠그고, 신호를 받을 때까지 커밋하지 않고 버팀
            Future<?> first = pool.submit(() -> tx.executeWithoutResult(status -> {
                workspaceRepository.findByIdForUpdate(workspaceId).orElseThrow();
                firstLocked.countDown();
                await(releaseFirst);
            }));
            assertThat(firstLocked.await(5, TimeUnit.SECONDS)).isTrue();

            // 트랜잭션 B: 같은 행을 잠그려 함 → A가 끝날 때까지 대기해야 함
            Future<?> second = pool.submit(() -> tx.executeWithoutResult(status ->
                workspaceRepository.findByIdForUpdate(workspaceId).orElseThrow()));

            Thread.sleep(500);
            assertThat(second.isDone()).as("A가 잠그고 있는 동안 B는 기다려야 함").isFalse();

            releaseFirst.countDown();          // A 커밋 → 잠금 해제
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);   // 이제 B도 끝남
            assertThat(second.isDone()).isTrue();
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
    }

    @AfterEach
    void cleanUp() {
        if (workspaceId != null) {
            workspaceRepository.deleteById(workspaceId); // FK 때문에 워크스페이스 먼저
        }
        if (memberId != null) {
            memberRepository.deleteById(memberId);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
