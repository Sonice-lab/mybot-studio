package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.junit.jupiter.api.function.Executable;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundReviewServiceTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired RefundReviewService service;
    @Autowired RefundRequestRepository requestRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private TokenTestFixture fixture;
    private LoginUser admin;
    private LoginUser client;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        String unique = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')",
            "refund-admin-" + unique, "refund-admin-" + unique + "@example.com");
        Long adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        admin = new LoginUser(adminId, Role.ADMIN);
        client = new LoginUser(fixture.memberId, Role.CLIENT);
        jdbc.update("UPDATE bots SET refund_block = TRUE WHERE id = ?", fixture.botId); // 신청 시 차단된 상태 흉내
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM notifications WHERE member_id IN (?, ?)", fixture.memberId, admin.id());
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", fixture.botId);
        jdbc.update("DELETE FROM members WHERE id = ?", admin.id());
        fixture.delete();
    }

    @Test
    void 반려_전에_읽어둔_요청이_그사이_승인되면_반려하지_않는다() {
        long id = newRequest();

        // 바깥 트랜잭션에서 먼저 읽어 1차 캐시에 REQUESTED를 넣어 둠
        // → 다른 스레드(별도 트랜잭션)가 승인하고 커밋
        // → 같은 바깥 트랜잭션 안에서 reject 호출 (@Transactional이 바깥 트랜잭션에 합류해 같은 1차 캐시를 씀)
        expectError(() -> tx.executeWithoutResult(status -> {
            requestRepository.findById(id);
            CompletableFuture.runAsync(() -> service.approve(admin, id)).join();
            service.reject(admin, id, "사유");
        }), CommonErrorCode.INVALID_STATE);

        RefundRequest saved = requestRepository.findById(id).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(RefundStatus.APPROVED);
        assertThat(refundBlock()).isTrue(); // 반려가 안 됐으니 차단 유지
    }

    @Test
    void 승인은_상태와_승인자만_기록한다() {
        long id = newRequest();

        RefundView view = service.approve(admin, id);

        RefundRequest saved = requestRepository.findById(id).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(RefundStatus.APPROVED);
        assertThat(saved.getApproverId()).isEqualTo(admin.id());
        assertThat(saved.getApprovedAt()).isNotNull();
        assertThat(saved.getPgStartedAt()).isNull(); // PG 실행은 아직
        assertThat(view.allowedActions()).isEmpty();
        assertThat(refundBlock()).isTrue();           // 승인해도 차단 유지
    }

    @Test
    void 이미_승인된_요청은_다시_승인하거나_반려할_수_없다() {
        long id = newRequest();
        service.approve(admin, id);

        expectError(() -> service.approve(admin, id), CommonErrorCode.INVALID_STATE);
        expectError(() -> service.reject(admin, id, "사유"), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 반려하면_차단이_풀리고_고객에게_알림이_간다() {
        long id = newRequest();

        RefundView view = service.reject(admin, id, "고객 귀책으로 확인됨");

        assertThat(view.status()).isEqualTo(RefundStatus.REJECTED);
        assertThat(refundBlock()).isFalse();
        String summary = jdbc.queryForObject(
            "SELECT summary FROM notifications WHERE member_id = ? AND event_key = ?",
            String.class, fixture.memberId, "REFUND_REJECTED:refund:" + id);
        assertThat(summary).contains("고객 귀책으로 확인됨");
    }

    @Test
    void 같은_챗봇에_진행_중인_다른_환불이_있으면_차단을_유지한다() {
        long first = newRequest();
        newRequest(); // 아직 REQUESTED

        service.reject(admin, first, "중복 신청");

        assertThat(refundBlock()).isTrue();
    }

    @Test
    void 고객은_승인도_반려도_할_수_없다() {
        long id = newRequest();

        expectError(() -> service.approve(client, id), CommonErrorCode.FORBIDDEN);
        expectError(() -> service.reject(client, id, "사유"), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 없는_요청은_404() {
        expectError(() -> service.approve(admin, Long.MAX_VALUE), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectError(() -> service.reject(admin, Long.MAX_VALUE, "사유"), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    private long newRequest() {
        return requestRepository.saveAndFlush(RefundRequest.requestByCustomer(fixture.botId, null, fixture.memberId,
            RefundKind.INITIAL, "플랫폼 오류", UUID.randomUUID().toString(), NOW)).getId();
    }

    private boolean refundBlock() {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT refund_block FROM bots WHERE id = ?",
            Boolean.class, fixture.botId));
    }

    private static void expectError(Executable action, ErrorCode code) {
        assertThatThrownBy(action::execute)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(code));
    }
}
