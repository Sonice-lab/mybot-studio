package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 같은 결제로 동시에 두 번 신청 → 하나만 접수 (#31, API-07-01)
// 두 요청이 각자 커밋해야 경쟁이 생기므로 테스트에 @Transactional을 붙이지 않고, 끝나면 직접 지움
// 어느 쪽이 이길지는 매번 다르므로 결과는 순서 없이 비교하고, 여러 번 반복해 우연히 통과하는 경우를 줄임
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundApplyConcurrencyTest {

    @Autowired
    private RefundApplyService applyService;

    @Autowired
    private JdbcTemplate jdbc;

    private TokenTestFixture customer;
    private long paymentId;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
    }

    // FK 순서: 환불 항목 → 환불 요청 → 작업의 결제 연결 해제 → 나머지는 fixture가 정리
    @AfterEach
    void cleanUp() {
        long botId = customer.botId;
        jdbc.update("DELETE i FROM refund_items i JOIN refund_requests r ON i.refund_id = r.id WHERE r.bot_id = ?",
            botId);
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", botId);
        jdbc.update("UPDATE production_jobs SET paid_payment_id = NULL WHERE bot_id = ?", botId);
        customer.delete();
    }

    @RepeatedTest(5)
    void 같은_결제로_동시에_두_번_신청하면_하나만_접수된다() throws Exception {
        LoginUser user = new LoginUser(customer.memberId, Role.CLIENT);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(); // 두 스레드가 준비되면 동시에 출발
                try {
                    applyService.apply(user, paymentId, "동시 신청 테스트");
                    return "OK";
                } catch (BusinessException e) {
                    return e.errorCode().name();
                }
            }));
        }
        ready.await();
        start.countDown();

        List<String> outcomes = new ArrayList<>();
        for (Future<String> future : futures) {
            outcomes.add(future.get(10, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(outcomes).containsExactlyInAnyOrder("OK", "REFUND_NOT_ELIGIBLE");
        assertThat(count("SELECT COUNT(*) FROM refund_requests WHERE bot_id = ?")).isEqualTo(1);
        assertThat(count("""
            SELECT COUNT(*) FROM refund_items i JOIN refund_requests r ON i.refund_id = r.id
            WHERE r.bot_id = ?
            """)).isEqualTo(1);
        Boolean blocked = jdbc.queryForObject("SELECT refund_block FROM bots WHERE id = ?", Boolean.class,
            customer.botId);
        assertThat(blocked).isTrue();
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class, customer.botId);
        return value == null ? 0 : value;
    }
}
