package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.error.PaymentErrorCode;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PaymentReconcileFacadeIntegrationTest {

    private static final String TOKEN = "fake-approval-token";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PaymentOrderRepository orders;

    @Autowired
    private PaymentReconcileFacade facade;

    @MockitoBean(name = "fakePaymentGateway")
    private PaymentGateway gateway;

    private final FakePaymentGateway fake = new FakePaymentGateway();

    private TokenTestFixture customer;
    private LoginUser actor;
    private String pgPaymentId;

    @BeforeEach
    void setUp() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            customer = TokenTestFixture.create(jdbc);
            actor = new LoginUser(customer.memberId, Role.CLIENT);
            pgPaymentId = "pay-" + UUID.randomUUID();
        });
    }

    @AfterEach
    void tearDown() {
        if (customer != null) {
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(transaction -> customer.delete());
        }
    }

    @Test
    void 승인_시작_커밋_후_PG를_호출하고_재요청은_조회만_수행한다() {
        Long orderId = saveOrder(Instant.now());
        fake.setPayment(new PgPayment(pgPaymentId, PgStatus.PENDING, 10000L, "KRW"));

        when(gateway.confirm(pgPaymentId, 10000L, TOKEN)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

            PaymentOrder committed = orders.findById(orderId).orElseThrow();
            assertThat(committed.getApprovalCommittedAt()).isNotNull();
            assertThat(committed.getStatus()).isEqualTo("PENDING");
            assertThat(committed.getPendingSlot()).isEqualTo(1);
            return fake.confirm(pgPaymentId, 10000L, TOKEN);
        });
        when(gateway.getPayment(pgPaymentId)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return fake.getPayment(pgPaymentId);
        });

        assertThat(facade.confirm(actor, orderId, TOKEN).status()).isEqualTo(PgStatus.PENDING);
        assertThat(facade.confirm(actor, orderId, null).status()).isEqualTo(PgStatus.PENDING);

        verify(gateway, times(1)).confirm(pgPaymentId, 10000L, TOKEN);
        verify(gateway, times(2)).getPayment(pgPaymentId);
    }

    @Test
    void 만료된_주문은_승인_시작을_기록하거나_PG를_호출하지_않는다() {
        Long orderId = saveOrder(Instant.now().minusSeconds(3600));

        assertThatThrownBy(() -> facade.confirm(actor, orderId, TOKEN))
            .isInstanceOf(BusinessException.class)
            .hasMessage(PaymentErrorCode.ORDER_EXPIRED.message());

        PaymentOrder order = orders.findById(orderId).orElseThrow();
        assertThat(order.getApprovalCommittedAt()).isNull();
        verify(gateway, never()).confirm(pgPaymentId, 10000L, TOKEN);
        verify(gateway, never()).getPayment(pgPaymentId);
    }

    private Long saveOrder(Instant createdAt) {
        return new TransactionTemplate(transactionManager).execute(transaction ->
            orders.saveAndFlush(PaymentOrder.create(
                customer.botId, null, "TOKEN", 10000L, "KRW",
                pgPaymentId, 500, "토큰 500개", createdAt
            )).getId()
        );
    }
}
