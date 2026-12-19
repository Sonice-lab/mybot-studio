package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import com.ragdesk.platform.support.websocket.WorkEventSignalPublisher.WorkChanged;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PaymentWorkChangedIntegrationTest {

    private static final long AMOUNT = 15000L;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Clock clock;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private SupportRoomService supportRoomService;

    @Autowired
    private PaymentOrderService paymentOrderService;

    @Autowired
    private PaymentApprovalStartTx approvalStartTx;

    @Autowired
    private PaymentConfirmationTx confirmationTx;

    @Autowired
    private PaymentOrderViewService orderViewService;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean(name = "brokerMessagingTemplate")
    private SimpMessagingTemplate messagingTemplate;

    private TransactionTemplate transaction;

    private Long customerId;
    private Long adminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long submissionId;
    private Long quoteId;

    private LoginUser customer;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(
            TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);

            customer = new LoginUser(customerId, Role.CLIENT);

            jdbc.update("""
                INSERT INTO workspaces (member_id)
                VALUES (?)
                """, customerId);

            workspaceId = lastInsertedId();

            botId = chatbotService.createCandidateBot(workspaceId);

            roomId = supportRoomService.createProductionRoom(
                workspaceId,
                botId
            );

            jdbc.update("""
                INSERT INTO production_jobs (
                    room_id, bot_id, kind, status, open_slot
                )
                VALUES (?, ?, 'INITIAL', 'QUOTED', 1)
                """, roomId, botId);

            jobId = lastInsertedId();

            jdbc.update("""
                INSERT INTO submissions (
                    job_id, version, object_key, filename,
                    size_bytes, page_count, sha256,
                    site_name, contact_text, submitted_by
                )
                VALUES (
                    ?, 1, ?, 'test.pdf', 100, 1,
                    UNHEX(REPEAT('00', 32)),
                    '테스트 사이트', '고객센터', ?
                )
                """, jobId, UUID.randomUUID().toString(), customerId);

            submissionId = lastInsertedId();

            LocalDateTime now = LocalDateTime.ofInstant(
                clock.instant(), ZoneOffset.UTC
            );

            jdbc.update("""
                INSERT INTO quotes (
                    job_id, submission_id, version, amount,
                    reason, status, expires_at,
                    agreed_at, agreed_by, author_id
                )
                VALUES (
                    ?, ?, 1, ?, '테스트 견적',
                    'AGREED', ?, ?, ?, ?
                )
                """, jobId,
                submissionId,
                AMOUNT,
                now.plusDays(1),
                now,
                customerId,
                adminId);

            quoteId = lastInsertedId();

            jdbc.update("""
                UPDATE production_jobs
                SET current_submission_id = ?,
                    current_quote_id = ?
                WHERE id = ?
                """, submissionId, quoteId, jobId);
        });

        clearInvocations(messagingTemplate);
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbc.update(
                "DELETE FROM payment_orders WHERE bot_id = ?",
                botId
            );

            jdbc.update("""
                UPDATE production_jobs
                SET current_submission_id = NULL,
                    current_quote_id = NULL
                WHERE id = ?
                """, jobId);

            jdbc.update(
                "DELETE FROM quotes WHERE job_id = ?",
                jobId
            );

            jdbc.update(
                "DELETE FROM submissions WHERE job_id = ?",
                jobId
            );

            jdbc.update(
                "DELETE FROM work_events WHERE job_id = ?",
                jobId
            );

            jdbc.update(
                "DELETE FROM production_jobs WHERE id = ?",
                jobId
            );

            jdbc.update(
                "DELETE FROM support_assignments WHERE room_id = ?",
                roomId
            );

            jdbc.update(
                "DELETE FROM support_rooms WHERE id = ?",
                roomId
            );

            jdbc.update(
                "DELETE FROM token_wallets WHERE bot_id = ?",
                botId
            );

            jdbc.update(
                "DELETE FROM bots WHERE id = ?",
                botId
            );

            jdbc.update(
                "DELETE FROM workspaces WHERE id = ?",
                workspaceId
            );

            jdbc.update(
                "DELETE FROM members WHERE id IN (?, ?)",
                customerId,
                adminId
            );
        });
    }

    @Test
    void 신규_주문_생성은_커밋_후_변경_신호를_발행한다() {
        Long orderId = transaction.execute(status -> {
            PaymentOrder order = paymentOrderService.createQuoteOrder(
                customer,
                quoteId
            );

            assertWorkChangedCount(0);
            return order.getId();
        });

        assertWorkChangedCount(1);
        assertThat(orderStatus(orderId)).isEqualTo("CREATED");
    }

    @Test
    void 신규_주문_생성_롤백은_변경_신호를_발행하지_않는다() {
        transaction.executeWithoutResult(status -> {
            paymentOrderService.createQuoteOrder(
                customer,
                quoteId
            );

            assertWorkChangedCount(0);
            status.setRollbackOnly();
        });

        assertWorkChangedCount(0);

        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM payment_orders
            WHERE quote_id = ?
            """, Long.class, quoteId))
            .isZero();
    }

    @Test
    void 최초_승인_시작은_커밋_후_한번만_신호를_발행한다() {
        Long orderId = createOrder();

        assertWorkChangedCount(1);

        transaction.executeWithoutResult(status -> {
            var plan = approvalStartTx.prepare(
                customer,
                orderId,
                "test-payment-token"
            );

            assertThat(plan.startApproval()).isTrue();
            assertWorkChangedCount(1);
        });

        assertWorkChangedCount(2);
        assertThat(orderStatus(orderId)).isEqualTo("PENDING");

        // 이미 승인 시작이 기록된 주문은 PG 결과 대조 경로로 처리한다.
        var repeated = approvalStartTx.prepare(
            customer,
            orderId,
            null
        );

        assertThat(repeated.startApproval()).isFalse();
        assertWorkChangedCount(2);
    }

    @Test
    void 승인_시작_롤백은_주문_상태와_신호를_변경하지_않는다() {
        Long orderId = createOrder();

        transaction.executeWithoutResult(status -> {
            approvalStartTx.prepare(
                customer,
                orderId,
                "test-payment-token"
            );

            assertWorkChangedCount(1);
            status.setRollbackOnly();
        });

        assertWorkChangedCount(1);
        assertThat(orderStatus(orderId)).isEqualTo("CREATED");

        assertThat(jdbc.queryForObject("""
            SELECT approval_committed_at
            FROM payment_orders
            WHERE id = ?
            """, LocalDateTime.class, orderId))
            .isNull();
    }

    @Test
    void 결제_실패_반영은_커밋_후_한번만_신호를_발행한다() {
        Long orderId = createOrder();
        startApproval(orderId);

        PgPayment failedLookup = failedLookup(orderId);

        assertWorkChangedCount(2);

        transaction.executeWithoutResult(status -> {
            assertThat(confirmationTx.recordFailure(
                orderId,
                failedLookup
            )).isTrue();

            assertWorkChangedCount(2);
        });

        assertWorkChangedCount(3);
        assertThat(orderStatus(orderId)).isEqualTo("FAILED");

        assertThat(jdbc.queryForObject("""
            SELECT pending_slot
            FROM payment_orders
            WHERE id = ?
            """, Integer.class, orderId))
            .isNull();

        // 이미 실패 처리된 주문에 대한 재호출은 추가 신호를 발생시키지 않는다.
        assertThat(confirmationTx.recordFailure(
            orderId,
            failedLookup
        )).isTrue();

        assertWorkChangedCount(3);
    }

    @Test
    void 결제_실패_반영_롤백은_신호를_발행하지_않는다() {
        Long orderId = createOrder();
        startApproval(orderId);

        PgPayment failedLookup = failedLookup(orderId);

        transaction.executeWithoutResult(status -> {
            assertThat(confirmationTx.recordFailure(
                orderId,
                failedLookup
            )).isTrue();

            assertWorkChangedCount(2);
            status.setRollbackOnly();
        });

        assertWorkChangedCount(2);
        assertThat(orderStatus(orderId)).isEqualTo("PENDING");

        assertThat(jdbc.queryForObject("""
            SELECT pending_slot
            FROM payment_orders
            WHERE id = ?
            """, Integer.class, orderId))
            .isEqualTo(1);
    }

    @Test
    void 중복_신규_주문과_단순_주문_조회는_추가_신호를_발행하지_않는다() {
        Long orderId = createOrder();

        assertThatThrownBy(() ->
            paymentOrderService.createQuoteOrder(customer, quoteId)
        )
            .isInstanceOf(BusinessException.class)
            .hasMessage(PaymentErrorCode.PAYMENT_PENDING.message());

        orderViewService.getOrder(customer, orderId);
        orderViewService.getOrder(customer, orderId);

        assertWorkChangedCount(1);
    }

    @Test
    void PG_결제_식별자가_일치하지_않으면_실패_신호를_발행하지_않는다() {
        Long orderId = createOrder();
        startApproval(orderId);

        PgPayment invalidLookup = new PgPayment(
            "invalid-payment-id",
            PgStatus.FAILED,
            AMOUNT,
            "KRW"
        );

        assertThat(confirmationTx.recordFailure(
            orderId,
            invalidLookup
        )).isFalse();

        assertWorkChangedCount(2);
        assertThat(orderStatus(orderId)).isEqualTo("PENDING");
    }

    @Test
    void 토큰_충전_승인과_실패는_제작_업무_신호를_발행하지_않는다() {
        PaymentOrder tokenOrder = PaymentOrder.create(
            botId,
            null,
            "TOKEN",
            AMOUNT,
            "KRW",
            "pay-token-" + UUID.randomUUID(),
            100,
            "토큰 충전",
            clock.instant()
        );

        Long orderId = orders.saveAndFlush(tokenOrder).getId();

        var plan = approvalStartTx.prepare(
            customer,
            orderId,
            "test-payment-token"
        );

        assertThat(plan.startApproval()).isTrue();
        assertWorkChangedCount(0);

        assertThat(confirmationTx.recordFailure(
            orderId,
            failedLookup(orderId)
        )).isTrue();

        assertThat(orderStatus(orderId)).isEqualTo("FAILED");
        assertWorkChangedCount(0);
    }

    private Long createOrder() {
        return paymentOrderService.createQuoteOrder(
            customer,
            quoteId
        ).getId();
    }

    private void startApproval(Long orderId) {
        approvalStartTx.prepare(
            customer,
            orderId,
            "test-payment-token"
        );
    }

    private PgPayment failedLookup(Long orderId) {
        String pgPaymentId = jdbc.queryForObject("""
            SELECT pg_payment_id
            FROM payment_orders
            WHERE id = ?
            """, String.class, orderId);

        return new PgPayment(
            pgPaymentId,
            PgStatus.FAILED,
            AMOUNT,
            "KRW"
        );
    }

    private String orderStatus(Long orderId) {
        return jdbc.queryForObject("""
            SELECT status
            FROM payment_orders
            WHERE id = ?
            """, String.class, orderId);
    }

    private void assertWorkChangedCount(int expectedCount) {
        verify(messagingTemplate, times(expectedCount)).convertAndSend(
            eq("/topic/rooms/" + roomId),
            argThat((Object message) ->
                message instanceof RoomEvent<?> event
                    && "WORK_CHANGED".equals(event.type())
                    && roomId.toString().equals(event.roomId())
                    && event.payload() instanceof WorkChanged payload
                    && jobId.toString().equals(payload.jobId())
            )
        );
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbc.update("""
            INSERT INTO members (
                issuer, subject, email, name, phone, role, status
            )
            VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
            """, "payment-work-changed-test",
            subject,
            subject + "@example.com",
            "테스트 회원",
            "010-0000-0001",
            role.name());

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbc.queryForObject(
            "SELECT LAST_INSERT_ID()", Long.class
        );
    }
}
