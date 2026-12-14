package com.ragdesk.platform.payment.refund.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.payment.refund.entity.RefundAttempt;
import com.ragdesk.platform.payment.refund.entity.RefundExecutionStatus;
import com.ragdesk.platform.payment.refund.entity.RefundItem;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// 환불 엔티티 3개 ↔ V2 테이블 매핑(ddl-auto: validate 통과)과 중복 방지 UK 확인
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundMappingTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired RefundRequestRepository requestRepository;
    @Autowired RefundItemRepository itemRepository;
    @Autowired RefundAttemptRepository attemptRepository;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;
    private long paymentId;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        paymentId = fixture.createPayment("refund-map-pg-" + fixture.botId);
    }

    @AfterEach
    void tearDown() {
        // 환불 행을 먼저 지움 (결제·챗봇을 FK로 참조)
        jdbc.update("""
                DELETE a FROM refund_attempts a
                JOIN refund_items i ON i.id = a.item_id
                JOIN refund_requests r ON r.id = i.refund_id
                WHERE r.bot_id = ?
                """, fixture.botId);
        jdbc.update("DELETE i FROM refund_items i JOIN refund_requests r ON r.id = i.refund_id WHERE r.bot_id = ?",
            fixture.botId);
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", fixture.botId);
        fixture.delete();
    }

    @Test
    void 환불_요청을_저장하고_요청_키로_다시_찾는다() {
        requestRepository.saveAndFlush(request("refund-key-1"));

        RefundRequest found = requestRepository.findByRequestKey("refund-key-1").orElseThrow();

        assertThat(found.getBotId()).isEqualTo(fixture.botId);
        assertThat(found.getRequesterId()).isEqualTo(fixture.memberId);
        assertThat(found.getKind()).isEqualTo(RefundKind.INITIAL);
        assertThat(found.getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(found.isAutoCreated()).isFalse();
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        // DB에는 enum 이름 문자열로 저장 (#32 대시보드가 이 값을 셈)
        assertThat(jdbc.queryForObject("SELECT status FROM refund_requests WHERE id = ?", String.class, found.getId()))
            .isEqualTo("REQUESTED");
    }

    @Test
    void 같은_요청_키는_두_번_저장되지_않는다() {
        requestRepository.saveAndFlush(request("refund-key-dup"));

        assertThatThrownBy(() -> requestRepository.saveAndFlush(request("refund-key-dup")))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 항목과_시도를_저장한다() {
        long refundId = requestRepository.saveAndFlush(request("refund-key-item")).getId();

        RefundItem item = itemRepository.saveAndFlush(
            RefundItem.create(refundId, paymentId, 5000, "exec-" + refundId, NOW));
        RefundAttempt attempt = attemptRepository.saveAndFlush(RefundAttempt.start(item.getId(), 1, NOW));

        assertThat(itemRepository.findByRefundIdOrderByIdAsc(refundId))
            .singleElement()
            .satisfies(found -> {
                assertThat(found.getAmount()).isEqualTo(5000);
                assertThat(found.getStatus()).isEqualTo(RefundExecutionStatus.READY);
                assertThat(found.getLotId()).isNull(); // 1차는 토큰 묶음 없음
            });
        assertThat(attemptRepository.findById(attempt.getId()).orElseThrow().getStatus())
            .isEqualTo(RefundExecutionStatus.PROCESSING);
    }

    @Test
    void 같은_요청에_같은_결제_항목은_하나만() {
        long refundId = requestRepository.saveAndFlush(request("refund-key-item-dup")).getId();
        itemRepository.saveAndFlush(RefundItem.create(refundId, paymentId, 5000, "exec-a-" + refundId, NOW));

        assertThatThrownBy(() -> itemRepository.saveAndFlush(
            RefundItem.create(refundId, paymentId, 5000, "exec-b-" + refundId, NOW)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    private RefundRequest request(String requestKey) {
        return RefundRequest.requestByCustomer(fixture.botId, null, fixture.memberId, RefundKind.INITIAL,
            "플랫폼 오류로 챗봇이 동작하지 않음", requestKey, NOW);
    }
}
