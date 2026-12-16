package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.payment.PgPayment;
import com.ragdesk.platform.global.external.payment.PgStatus;
import com.ragdesk.platform.payment.entity.PaymentOrder;
import com.ragdesk.platform.payment.repository.PaymentOrderRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PaymentReconcileFacadeIntegrationTest {

    private static final String TOKEN = "fake-approval-token";
    private static final String TOKEN_BODY = "{\"paymentToken\":\"fake-approval-token\"}";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PaymentOrderRepository orders;

    @MockitoBean(name = "fakePaymentGateway")
    private PaymentGateway gateway;

    private final FakePaymentGateway fake = new FakePaymentGateway();

    private TokenTestFixture customer;
    private String pgPaymentId;

    @BeforeEach
    void setUp() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction ->
            customer = TokenTestFixture.create(jdbc)
        );
        pgPaymentId = "pay-" + UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        if (customer != null) {
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(transaction -> customer.delete());
        }
    }

    @Test
    void 미확정이면_202이고_재요청은_조회만_수행한다() throws Exception {
        Long orderId = saveOrder(Instant.now());
        fake.setPayment(new PgPayment(pgPaymentId, PgStatus.PENDING, 10000L, "KRW"));
        stubGateway(orderId);

        confirm(orderId, TOKEN_BODY)
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.data.status").value("PENDING"));
        confirm(orderId, "{}").andExpect(status().isAccepted());

        verify(gateway, times(1)).confirm(pgPaymentId, 10000L, TOKEN);
        verify(gateway, times(2)).getPayment(pgPaymentId);
    }

    @Test
    void 정상_확정이면_200이고_확정된_주문의_재요청은_PG를_호출하지_않는다() throws Exception {
        Long orderId = saveOrder(Instant.now());
        stubGateway(orderId);

        confirm(orderId, TOKEN_BODY)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PAID"))
            .andExpect(jsonPath("$.data.paymentId").isString());
        confirm(orderId, "{}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PAID"));

        verify(gateway, times(1)).confirm(pgPaymentId, 10000L, TOKEN);
        verify(gateway, times(1)).getPayment(pgPaymentId);
    }

    @Test
    void 만료_주문은_409이고_PG를_호출하지_않는다() throws Exception {
        Long orderId = saveOrder(Instant.now().minusSeconds(3600));

        confirm(orderId, TOKEN_BODY).andExpect(status().isConflict());

        assertThat(orders.findById(orderId).orElseThrow().getApprovalCommittedAt()).isNull();
        verifyNoInteractions(gateway);
    }

    private void stubGateway(Long orderId) {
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
    }

    private ResultActions confirm(Long orderId, String body) throws Exception {
        return mvc.perform(post("/api/v1/payment-orders/{orderId}/confirm", orderId)
            .with(csrf())
            .header("X-Dev-User-Id", Long.toString(customer.memberId))
            .header("X-Dev-Role", "CLIENT")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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
