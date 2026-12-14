package com.ragdesk.platform.payment.refund.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import com.ragdesk.platform.token.TokenTestFixture;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RefundRequestServiceTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired RefundRequestService service;
    @Autowired RefundReviewService reviewService;
    @Autowired RefundRequestRepository requestRepository;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;      // 요청한 고객과 그 챗봇
    private TokenTestFixture otherFixture; // 다른 고객과 그 챗봇
    private LoginUser admin;
    private LoginUser client;
    private LoginUser otherClient;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        otherFixture = TokenTestFixture.create(jdbc);
        String unique = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES ('test', ?, ?, 'ADMIN', 'ACTIVE')",
            "refund-admin-" + unique, "refund-admin-" + unique + "@example.com");
        Long adminId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        admin = new LoginUser(adminId, Role.ADMIN);
        client = new LoginUser(fixture.memberId, Role.CLIENT);
        otherClient = new LoginUser(otherFixture.memberId, Role.CLIENT);
        jdbc.update("UPDATE bots SET refund_block = TRUE WHERE id = ?", fixture.botId); // 신청 시 차단된 상태 흉내
    }

    @AfterEach
    void tearDown() {
        jdbc.update("DELETE FROM refund_requests WHERE bot_id = ?", fixture.botId);
        jdbc.update("DELETE FROM members WHERE id = ?", admin.id());
        fixture.delete();
        otherFixture.delete();
    }

    @Test
    void 고객은_자기_챗봇의_요청을_보고_취소_버튼을_받는다() {
        long id = newRequest();

        RefundView view = service.get(client, id);

        assertThat(view.id()).isEqualTo(String.valueOf(id));
        assertThat(view.allowedActions()).containsExactly("CANCEL");
    }

    @Test
    void 운영자는_같은_요청에서_승인_반려_버튼을_받는다() {
        long id = newRequest();

        assertThat(service.get(admin, id).allowedActions()).containsExactly("APPROVE", "REJECT");
    }

    @Test
    void 다른_고객의_요청은_없는_것처럼_보인다() {
        long id = newRequest();

        expectError(() -> service.get(otherClient, id), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 취소하면_CANCELED가_되고_차단이_풀린다() {
        long id = newRequest();

        RefundView view = service.cancel(client, id);

        assertThat(view.status()).isEqualTo(RefundStatus.CANCELED);
        assertThat(view.allowedActions()).isEmpty();
        assertThat(requestRepository.findById(id).orElseThrow().getStatus()).isEqualTo(RefundStatus.CANCELED);
        assertThat(refundBlock()).isFalse();
    }

    @Test
    void 승인된_요청은_취소할_수_없다() {
        long id = newRequest();
        reviewService.approve(admin, id);

        expectError(() -> service.cancel(client, id), CommonErrorCode.INVALID_STATE);
        assertThat(refundBlock()).isTrue();
    }

    @Test
    void 운영자는_취소할_수_없다() {
        long id = newRequest();

        expectError(() -> service.cancel(admin, id), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 다른_고객은_취소할_수_없고_차단도_그대로다() {
        long id = newRequest();

        expectError(() -> service.cancel(otherClient, id), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertThat(requestRepository.findById(id).orElseThrow().getStatus()).isEqualTo(RefundStatus.REQUESTED);
        assertThat(refundBlock()).isTrue();
    }

    @Test
    void 운영자_목록은_최신순_30건이고_다음_커서로_이어서_본다() {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 31; i++) {
            ids.add(newRequest()); // 방금 만든 31건이 DB에서 가장 큰 id들
        }

        CursorPage<RefundView> first = service.list(admin, null, null, null);
        assertThat(first.items()).hasSize(30);
        assertThat(first.items().getFirst().id()).isEqualTo(String.valueOf(ids.getLast())); // 가장 최근
        assertThat(first.nextCursor()).isNotNull();

        CursorPage<RefundView> second = service.list(admin, first.nextCursor(), null, null);
        assertThat(second.items().getFirst().id()).isEqualTo(String.valueOf(ids.getFirst())); // 31번째 = 가장 오래된 것
    }

    @Test
    void 상태로_거르면_그_상태만_나온다() {
        long requested = newRequest();
        long approved = newRequest();
        reviewService.approve(admin, approved);

        CursorPage<RefundView> page = service.list(admin, null, RefundStatus.APPROVED, null);

        assertThat(page.items()).extracting(RefundView::id)
            .contains(String.valueOf(approved))
            .doesNotContain(String.valueOf(requested));
        assertThat(page.items()).allMatch(v -> v.status() == RefundStatus.APPROVED);
    }

    @Test
    void 잘못된_커서는_400() {
        expectError(() -> service.list(admin, "not-a-cursor!", null, null), CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 고객_목록은_아직_막혀_있다() {
        expectError(() -> service.list(client, null, null, null), CommonErrorCode.FORBIDDEN);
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
