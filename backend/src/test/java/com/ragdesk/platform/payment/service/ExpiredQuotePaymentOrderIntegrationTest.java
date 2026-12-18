package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.service.QuotePaymentAccessService;
import com.ragdesk.platform.application.service.QuotePaymentAccessService.OrderSource;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import({TestcontainersConfiguration.class, ExpiredQuotePaymentOrderIntegrationTest.FixedClock.class})
@ActiveProfiles("test")
@Transactional
class ExpiredQuotePaymentOrderIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-16T01:00:00Z");
    private static final long AMOUNT = 15000L;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentOrderService orderService;

    @MockitoBean
    private QuotePaymentAccessService quoteAccess;

    private LoginUser actor;
    private Long botId;
    private Long quoteId;

    @BeforeEach
    void setUp() {
        TokenTestFixture customer = TokenTestFixture.create(jdbc);
        actor = new LoginUser(customer.memberId, Role.CLIENT);
        botId = customer.botId;

        Long jobId = jdbc.queryForObject(
            "SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, botId
        );
        Long submissionId = jdbc.queryForObject(
            "SELECT id FROM submissions WHERE job_id = ?", Long.class, jobId
        );

        String subject = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')
            """, subject, subject + "@example.com");
        Long adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbc.update("""
            INSERT INTO quotes (
                job_id, submission_id, version, amount, reason, status,
                expires_at, agreed_at, agreed_by, author_id
            )
            VALUES (?, ?, 1, ?, '주문 만료 검증', 'AGREED',
                    '2026-12-17 01:00:00', '2026-12-16 00:00:00', ?, ?)
            """, jobId, submissionId, AMOUNT, customer.memberId, adminId);
        quoteId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        when(quoteAccess.prepareQuoteOrder(actor, quoteId))
            .thenReturn(new OrderSource(botId, new PayableQuote(quoteId, jobId, AMOUNT, "KRW")));
    }

    @Test
    void 만료된_미시작_주문을_종료하고_같은_견적으로_새_주문을_생성한다() {
        Long expiredOrderId = saveOrder(NOW.minusSeconds(1801), false);
        String previousPgId = orders.findById(expiredOrderId).orElseThrow().getPgPaymentId();
        entityManager.clear();

        PaymentOrder replacement = orderService.createQuoteOrder(actor, quoteId);
        orders.flush();
        entityManager.clear();

        PaymentOrder expired = orders.findById(expiredOrderId).orElseThrow();
        assertThat(expired.getStatus()).isEqualTo("EXPIRED");
        assertThat(expired.getPendingSlot()).isNull();
        assertThat(expired.getApprovalCommittedAt()).isNull();

        assertThat(replacement.getId()).isNotEqualTo(expiredOrderId);
        assertThat(replacement.getPgPaymentId()).isNotEqualTo(previousPgId);
        assertThat(replacement.getStatus()).isEqualTo("CREATED");
        assertThat(replacement.getPendingSlot()).isEqualTo(1);
        assertThat(replacement.getExpiresAt()).isEqualTo(NOW.plusSeconds(1800));
    }

    @Test
    void 만료_시각이_지난_UNKNOWN_주문은_새_주문을_막는다() {
        Long unresolvedOrderId = saveOrder(NOW.minusSeconds(1801), true);
        jdbc.update("UPDATE payment_orders SET status = 'UNKNOWN' WHERE id = ?", unresolvedOrderId);

        assertPendingConflict();

        PaymentOrder unresolved = orders.findById(unresolvedOrderId).orElseThrow();
        assertThat(unresolved.getStatus()).isEqualTo("UNKNOWN");
        assertThat(unresolved.getPendingSlot()).isEqualTo(1);
        assertThat(unresolved.getApprovalCommittedAt()).isNotNull();
    }

    @Test
    void 만료_시각과_현재_시각이_같으면_기존_주문의_슬롯을_유지한다() {
        Long orderId = saveOrder(NOW.minusSeconds(1800), false);

        assertPendingConflict();

        PaymentOrder order = orders.findById(orderId).orElseThrow();
        assertThat(order.getExpiresAt()).isEqualTo(NOW);
        assertThat(order.getStatus()).isEqualTo("CREATED");
        assertThat(order.getPendingSlot()).isEqualTo(1);
    }

    private Long saveOrder(Instant createdAt, boolean approvalStarted) {
        PaymentOrder order = PaymentOrder.create(
            botId, quoteId, "PRODUCTION", AMOUNT, "KRW",
            "pay-" + UUID.randomUUID(), null, "챗봇 제작", createdAt
        );
        if (approvalStarted) {
            order.startApproval(createdAt.plusSeconds(1));
        }

        Long id = orders.saveAndFlush(order).getId();
        entityManager.clear();
        return id;
    }

    private void assertPendingConflict() {
        assertThatThrownBy(() -> orderService.createQuoteOrder(actor, quoteId))
            .isInstanceOf(BusinessException.class)
            .hasMessage(PaymentErrorCode.PAYMENT_PENDING.message());
    }

    @TestConfiguration
    static class FixedClock {

        @Bean
        @Primary
        Clock expiredQuoteOrderTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
