package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.knowledge.service.GenerationDispatcher;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import com.ragdesk.platform.support.websocket.WorkEventSignalPublisher.WorkChanged;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PaymentCompletionRaceIntegrationTest {

    private static final String CONFIRM = "/api/v1/payment-orders/{orderId}/confirm";
    private static final String WEBHOOK = "/api/v1/webhooks/portone";
    private static final String TOKEN = "race-test-token";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentConfirmationTx confirmation;

    @MockitoBean(name = "fakePaymentGateway")
    private PaymentGateway gateway;

    @MockitoBean
    private SimpMessagingTemplate messagingTemplate;

    // #38 생성 실행 등록은 실제 DB로 확인하고, 커밋 후 생성 워커 호출만 대체한다.
    @MockitoBean
    private GenerationDispatcher generationDispatcher;

    private TransactionTemplate transaction;
    private TokenTestFixture customer;
    private Long adminId;
    private Long jobId;
    private Long roomId;
    private Long quoteId;
    private Long orderId;
    private String pgPaymentId;
    private Instant createdAt;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            customer = TokenTestFixture.create(jdbc);
            jobId = jdbc.queryForObject(
                "SELECT id FROM production_jobs WHERE bot_id = ?",
                Long.class,
                customer.botId
            );
            roomId = jdbc.queryForObject(
                "SELECT room_id FROM production_jobs WHERE id = ?",
                Long.class,
                jobId
            );
            Long submissionId = jdbc.queryForObject(
                "SELECT id FROM submissions WHERE job_id = ?",
                Long.class,
                jobId
            );

            String subject = UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO members (issuer, subject, email, role, status)
                VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
                """, subject, subject + "@example.com");

            adminId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class
            );

            jdbc.update("""
                INSERT INTO quotes (
                    job_id, submission_id, version, amount, reason, status,
                    expires_at, agreed_at, agreed_by, author_id
                )
                VALUES (?, ?, 1, 15000, '동시 결제 확정 검증', 'AGREED',
                        UTC_TIMESTAMP(6) + INTERVAL 1 DAY, UTC_TIMESTAMP(6), ?, ?)
                """, jobId, submissionId, customer.memberId, adminId);

            quoteId = jdbc.queryForObject(
                "SELECT LAST_INSERT_ID()", Long.class
            );

            jdbc.update("""
                UPDATE production_jobs
                SET status = 'QUOTED', current_quote_id = ?, current_submission_id = ?
                WHERE id = ?
                """, quoteId, submissionId, jobId);

            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
            pgPaymentId = "pay-" + UUID.randomUUID();

            orderId = orders.saveAndFlush(PaymentOrder.create(
                customer.botId,
                quoteId,
                "PRODUCTION",
                15000L,
                "KRW",
                pgPaymentId,
                null,
                "챗봇 제작",
                createdAt
            )).getId();
        });
    }

    @AfterEach
    void tearDown() {
        if (customer == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM pg_events WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM work_events WHERE job_id = ?", jobId);
            jdbc.update("DELETE FROM generation_runs WHERE job_id = ?", jobId);

            jdbc.update("""
                UPDATE production_jobs
                SET paid_payment_id = NULL,
                    current_quote_id = NULL,
                    current_submission_id = NULL
                WHERE id = ?
                """, jobId);

            jdbc.update("DELETE FROM payments WHERE order_id = ?", orderId);
            jdbc.update("DELETE FROM payment_orders WHERE id = ?", orderId);
            jdbc.update("DELETE FROM quotes WHERE id = ?", quoteId);

            // 결제 완료 시 운영자에게 저장된 알림(PAYMENT_RECEIVED)을 먼저 지운다
            jdbc.update("DELETE FROM notifications WHERE target_type = 'PRODUCTION_JOB' AND target_id = ?", jobId);
            jdbc.update("DELETE FROM notifications WHERE member_id = ?", adminId);

            customer.delete();

            jdbc.update("DELETE FROM members WHERE id = ?", adminId);
        });
    }

    @Test
    void confirm과_웹훅이_동시에_확정해도_결제_및_생성은_한번이고_상태별_신호는_한번이다()
        throws Exception {

        PgPayment result = successfulPayment();
        String eventKey = UUID.randomUUID().toString();

        String body = """
            {"type":"Transaction.Paid","data":{"paymentId":"%s"}}
            """.formatted(pgPaymentId);

        CountDownLatch confirmReachedLookup = new CountDownLatch(1);
        CyclicBarrier bothRequestsReachedLookup = new CyclicBarrier(2);

        when(gateway.confirm(pgPaymentId, 15000L, TOKEN))
            .thenReturn(result);

        when(gateway.verifyWebhook(body, Map.of(
            "webhook-id", eventKey,
            "webhook-signature", FakePaymentGateway.VALID_SIGNATURE
        ))).thenReturn(true);

        when(gateway.getPayment(pgPaymentId)).thenAnswer(invocation -> {
            confirmReachedLookup.countDown();
            bothRequestsReachedLookup.await(10, TimeUnit.SECONDS);
            return result;
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Integer> confirmResponse = executor.submit(() ->
                mvc.perform(post(CONFIRM, orderId)
                        .with(csrf())
                        .header(
                            "X-Dev-User-Id",
                            Long.toString(customer.memberId)
                        )
                        .header("X-Dev-Role", "CLIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentToken\":\"" + TOKEN + "\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus()
            );

            assertThat(
                confirmReachedLookup.await(10, TimeUnit.SECONDS)
            ).isTrue();

            // 최초 승인 시작이 커밋되어 업무 변경 신호가 한 번 발행된다.
            assertWorkChangedCount(1);

            Future<Integer> webhookResponse = executor.submit(() ->
                mvc.perform(post(WEBHOOK)
                        .header("webhook-id", eventKey)
                        .header(
                            "webhook-signature",
                            FakePaymentGateway.VALID_SIGNATURE
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                    .andReturn()
                    .getResponse()
                    .getStatus()
            );

            assertThat(confirmResponse.get(15, TimeUnit.SECONDS))
                .isEqualTo(200);

            assertThat(webhookResponse.get(15, TimeUnit.SECONDS))
                .isEqualTo(204);
        } finally {
            executor.shutdownNow();

            assertThat(
                executor.awaitTermination(15, TimeUnit.SECONDS)
            ).isTrue();
        }

        assertThat(count(
            "SELECT COUNT(*) FROM payments WHERE order_id = ?",
            orderId
        )).isEqualTo(1L);

        assertThat(count(
            "SELECT COUNT(*) FROM generation_runs WHERE job_id = ?",
            jobId
        )).isEqualTo(1L);

        assertThat(count("""
            SELECT COUNT(*)
            FROM work_events
            WHERE job_id = ?
              AND type = 'PAYMENT_CONFIRMED'
            """, jobId)).isEqualTo(1L);

        // 최초 승인 시작 1회와 결제 성공 확정 1회
        assertWorkChangedCount(2);

        mvc.perform(get("/api/v1/payment-orders/{orderId}", orderId)
                .header("X-Dev-User-Id", Long.toString(customer.memberId))
                .header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isOk());

        // 단순 주문 조회로 추가 신호가 발생하지 않는다.
        assertWorkChangedCount(2);
    }

    @Test
    void 제작_결제는_커밋_후에만_신호를_발행하고_중복_확정은_추가_발행하지_않는다() {
        startApproval();
        PgPayment result = successfulPayment();

        Long confirmedPaymentId = transaction.execute(status -> {
            Long id = confirmation.confirm(orderId, result, result)
                .orElseThrow();

            assertWorkChangedCount(0);
            return id;
        });

        assertWorkChangedCount(1);

        assertThat(confirmation.confirm(orderId, result, null))
            .contains(confirmedPaymentId);

        assertWorkChangedCount(1);
    }

    @Test
    void 확정_롤백은_결제와_생성_등록을_되돌리고_변경_신호를_발행하지_않는다() {
        startApproval();
        PgPayment result = successfulPayment();

        transaction.executeWithoutResult(status -> {
            assertThat(confirmation.confirm(orderId, result, result))
                .isPresent();

            assertWorkChangedCount(0);
            status.setRollbackOnly();
        });

        assertThat(count(
            "SELECT COUNT(*) FROM payments WHERE order_id = ?",
            orderId
        )).isZero();

        assertThat(count(
            "SELECT COUNT(*) FROM generation_runs WHERE job_id = ?",
            jobId
        )).isZero();

        assertThat(count("""
            SELECT COUNT(*)
            FROM work_events
            WHERE job_id = ?
              AND type = 'PAYMENT_CONFIRMED'
            """, jobId)).isZero();

        assertThat(jdbc.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?",
            String.class,
            jobId
        )).isEqualTo("QUOTED");

        assertThat(jdbc.queryForObject(
            "SELECT paid_payment_id FROM production_jobs WHERE id = ?",
            Long.class,
            jobId
        )).isNull();

        PaymentOrder order = orders.findById(orderId).orElseThrow();

        assertThat(order.getStatus()).isEqualTo("PENDING");
        assertThat(order.getPendingSlot()).isEqualTo(1);
        assertThat(order.getApprovalCommittedAt()).isEqualTo(createdAt);

        assertWorkChangedCount(0);
    }

    private void startApproval() {
        transaction.executeWithoutResult(status ->
            orders.findByIdForUpdate(orderId)
                .orElseThrow()
                .startApproval(createdAt)
        );
    }

    private PgPayment successfulPayment() {
        return new PgPayment(
            pgPaymentId,
            PgStatus.SUCCEEDED,
            15000L,
            "KRW",
            "tx-" + pgPaymentId,
            Instant.now().truncatedTo(ChronoUnit.MICROS)
        );
    }

    private Long count(String sql, Long id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private void assertWorkChangedCount(int expectedCount) {
        verify(messagingTemplate, times(expectedCount)).convertAndSend(
            eq("/topic/rooms/" + roomId),
            argThat((Object message) ->
                message instanceof RoomEvent<?> event
                    && "WORK_CHANGED".equals(event.type())
                    && roomId.toString().equals(event.roomId())
                    && event.payload() instanceof WorkChanged payload
                    && jobId.toString().equals(payload.jobId()))
        );
    }
}
