package com.ragdesk.platform.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.repository.PaymentQueryRow;
import com.ragdesk.platform.token.TokenTestFixture;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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
class PaymentQueryServiceIntegrationTest {

    @Autowired
    private PaymentQueryService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void pagesOwnedPaymentsByCreatedAtAndId() {
        var owner = TokenTestFixture.create(jdbc);
        var other = TokenTestFixture.create(jdbc);
        var customer = new LoginUser(owner.memberId, Role.CLIENT);
        Instant sameTime = Instant.parse("2026-12-16T03:00:00Z");

        long older = createPayment(owner, sameTime.minusSeconds(1));
        long firstAtSameTime = createPayment(owner, sameTime);
        long otherPayment = createPayment(other, sameTime);
        long lastAtSameTime = createPayment(owner, sameTime);

        var firstPage = service.listPayments(customer, null, 1);
        assertThat(firstPage.items()).extracting(PaymentQueryRow::id)
            .containsExactly(lastAtSameTime);
        assertThat(firstPage.nextCursor()).isNotNull();

        var secondPage = service.listPayments(customer, firstPage.nextCursor(), 1);
        assertThat(secondPage.items()).extracting(PaymentQueryRow::id)
            .containsExactly(firstAtSameTime);
        assertThat(secondPage.nextCursor()).isNotNull();

        var lastPage = service.listPayments(customer, secondPage.nextCursor(), 1);
        assertThat(lastPage.items()).extracting(PaymentQueryRow::id)
            .containsExactly(older);
        assertThat(lastPage.nextCursor()).isNull();

        var operator = new LoginUser(owner.memberId, Role.ADMIN);
        assertThat(service.listPayments(operator, null, 100).items())
            .extracting(PaymentQueryRow::id)
            .containsSubsequence(lastAtSameTime, otherPayment, firstAtSameTime, older);
    }

    @Test
    void readsStoredSnapshotsAndChecksDetailOwnership() {
        var owner = TokenTestFixture.create(jdbc);
        var other = TokenTestFixture.create(jdbc);
        long paymentId = createPayment(owner, Instant.parse("2026-12-16T03:00:00Z"));

        jdbc.update("""
            update payment_orders
            set product_name = ?
            where id = (select order_id from payments where id = ?)
            """, "주문 당시 상품명", paymentId);

        var ownCustomer = new LoginUser(owner.memberId, Role.CLIENT);
        var otherCustomer = new LoginUser(other.memberId, Role.CLIENT);
        var operator = new LoginUser(owner.memberId, Role.ADMIN);

        var payment = service.getPayment(ownCustomer, paymentId);
        assertThat(payment.productName()).isEqualTo("주문 당시 상품명");
        assertThat(payment.amount()).isEqualTo(5000L);
        assertThat(service.getPayment(operator, paymentId)).isEqualTo(payment);

        assertThatThrownBy(() -> service.getPayment(otherCustomer, paymentId))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
        assertThatThrownBy(() -> service.getPayment(ownCustomer, Long.MAX_VALUE))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    @Test
    void returnsAnEmptyPageAndValidatesListInputs() {
        var owner = TokenTestFixture.create(jdbc);
        var customer = new LoginUser(owner.memberId, Role.CLIENT);

        var page = service.listPayments(customer, null, null);
        assertThat(page.items()).isEmpty();
        assertThat(page.nextCursor()).isNull();

        assertThatThrownBy(() -> service.listPayments(customer, null, 0))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.listPayments(customer, null, 101))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.listPayments(customer, "%%%", 30))
            .isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
    }

    private long createPayment(TokenTestFixture owner, Instant createdAt) {
        long paymentId = owner.createPayment("query-" + UUID.randomUUID());
        jdbc.update("update payments set created_at = ? where id = ?",
            Timestamp.from(createdAt), paymentId);
        return paymentId;
    }
}
