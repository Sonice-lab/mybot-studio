package com.ragdesk.platform.notification.service;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 실제 커밋·롤백·동시 호출을 확인 (#24 테스트 항목)
// 다른 알림 테스트와 달리 클래스에 @Transactional을 붙이지 않음: 테스트 전체가 롤백되면 커밋·롤백 동작을 볼 수 없음
// 대신 직접 넣은 회원·알림은 테스트가 끝날 때마다 지움
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class NotificationTransactionTest {

    private static final Instant T0 = Instant.parse("2026-12-08T03:00:00Z");
    private static final String GOOGLE = "https://accounts.google.com";
    private static final NotificationTarget QUOTE_15 = new NotificationTarget(NotificationTargetType.QUOTE, 15L);

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private final List<Long> memberIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanUp() {
        for (Long memberId : memberIds) {
            jdbc.update("DELETE FROM notifications WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM members WHERE id = ?", memberId);
        }
        memberIds.clear();
    }

    @Test
    void notificationIsNotSavedWhenBusinessTransactionRollsBack() {
        Long client = insertClient("n-tx-rollback");

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            notificationService.recordOnce(client, "QUOTE_OFFERED:quote:15",
                NotificationType.QUOTE_OFFERED, QUOTE_15, "견적이 도착했습니다.");
            throw new IllegalStateException("업무 처리 실패");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(countOf(client)).isZero();
    }

    @Test
    void duplicateCallDoesNotBreakTheCallersTransaction() {
        Long client = insertClient("n-tx-duplicate");

        // 중복 호출 뒤에도 같은 트랜잭션이 정상 커밋되어야 함 (예외로 rollback-only가 되면 여기서 실패)
        tx.executeWithoutResult(status -> {
            notificationService.recordOnce(client, "QUOTE_OFFERED:quote:15",
                NotificationType.QUOTE_OFFERED, QUOTE_15, "견적이 도착했습니다.");
            notificationService.recordOnce(client, "QUOTE_OFFERED:quote:15",
                NotificationType.QUOTE_OFFERED, QUOTE_15, "다시 불러도 1건");
        });

        assertThat(countOf(client)).isEqualTo(1);
    }

    @Test
    void concurrentCallsWithSameEventKeyStoreOnceAndAllCommit() throws Exception {
        Long client = insertClient("n-tx-concurrent");
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                Callable<Void> task = () -> {
                    ready.countDown();
                    go.await();
                    tx.executeWithoutResult(status -> notificationService.recordOnce(client,
                        "QUOTE_OFFERED:quote:15", NotificationType.QUOTE_OFFERED, QUOTE_15, "동시 호출"));
                    return null;
                };
                futures.add(pool.submit(task));
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown(); // 모든 스레드를 동시에 출발

            for (Future<Void> future : futures) {
                future.get(30, TimeUnit.SECONDS); // 하나라도 예외·교착이면 여기서 실패
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(countOf(client)).isEqualTo(1);
    }

    // 직접 커밋되는 SQL로 넣고, cleanUp에서 지움
    private Long insertClient(String subject) {
        jdbc.update("INSERT INTO members (created_at, updated_at, issuer, subject, email, role, status) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)",
            Timestamp.from(T0), Timestamp.from(T0), GOOGLE, subject, "x@example.com",
            Role.CLIENT.name(), "ACTIVE");
        Long id = jdbc.queryForObject("SELECT id FROM members WHERE issuer = ? AND subject = ?",
            Long.class, GOOGLE, subject);
        memberIds.add(id);
        return id;
    }

    private long countOf(Long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE member_id = ?", Long.class, memberId);
    }
}
