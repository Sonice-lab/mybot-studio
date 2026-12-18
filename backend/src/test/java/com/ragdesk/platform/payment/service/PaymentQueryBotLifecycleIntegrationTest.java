package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.token.TokenTestFixture;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class PaymentQueryBotLifecycleIntegrationTest {

    @Autowired
    private PaymentQueryService service;

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
        "PROVISIONING, PAID, 0",
        "REVOKED, REFUNDED, 15000"
    })
    void ownerCanReadProductionPaymentInListAndDetailRegardlessOfBotLifecycle(
        BotLifecycle lifecycle, String paymentStatus, long refundedAmount
    ) {
        var owner = TokenTestFixture.create(jdbc);
        long paymentId = ProductionPaymentFixture.create(jdbc, owner.botId, 15000);

        jdbc.update("UPDATE bots SET lifecycle = ? WHERE id = ?",
            lifecycle.name(), owner.botId);
        jdbc.update("UPDATE payments SET status = ?, refunded_amount = ? WHERE id = ?",
            paymentStatus, refundedAmount, paymentId);

        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        var page = service.listPayments(customer, null, 30);
        var detail = service.getPayment(customer, paymentId);

        assertThat(page.items()).containsExactly(detail);
        assertThat(page.nextCursor()).isNull();
        assertThat(detail.id()).isEqualTo(paymentId);
        assertThat(detail.botId()).isEqualTo(owner.botId);
        assertThat(detail.kind()).isEqualTo("PRODUCTION");
        assertThat(detail.status()).isEqualTo(paymentStatus);
        assertThat(detail.refundedAmount()).isEqualTo(refundedAmount);
    }
}
