package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.dto.ImpossibleView;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.payment.ProductionPaymentFixture;
import com.ragdesk.platform.support.error.SupportErrorCode;
import com.ragdesk.platform.token.TokenTestFixture;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 제작 불가 판정·철회 (#80, API-05-09·10). 테스트 트랜잭션이 끝나면 롤백됨. Docker 필요
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ImpossibleJudgementServiceTest {

    @Autowired ImpossibleJudgementService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;

    private TokenTestFixture customer;
    private long jobId;
    private long paymentId;
    private LoginUser admin;

    @BeforeEach
    void setUp() {
        customer = TokenTestFixture.create(jdbc);
        paymentId = ProductionPaymentFixture.create(jdbc, customer.botId, 15000);
        jobId = jdbc.queryForObject("SELECT id FROM production_jobs WHERE bot_id = ?", Long.class, customer.botId);
        // 결제 뒤 자동 테스트에서 막힌 작업
        setJobStatus("TEST_FAILED");
        admin = new LoginUser(insertMember("ADMIN"), Role.ADMIN);
    }

    @Test
    void 판정하면_작업이_IMPOSSIBLE이_되고_환불_요청_1건이_자동_등록된다() {
        ImpossibleView view = service.judge(admin, jobId, "  자료 손상으로 제작 불가  ");

        assertThat(view.job().status()).isEqualTo(ProductionJobStatus.IMPOSSIBLE);
        assertThat(jobRow("status")).isEqualTo("IMPOSSIBLE");
        assertThat(jobRow("resume_status")).isEqualTo("TEST_FAILED"); // 철회 때 돌아갈 상태
        assertThat(jobRow("impossible_round")).isEqualTo("1");
        assertThat(text("SELECT CONCAT(kind, ':', status, ':', auto_created, ':', reason) FROM refund_requests WHERE id = ?",
            Long.valueOf(view.refundRequestId()))).isEqualTo("INITIAL:REQUESTED:1:자료 손상으로 제작 불가");
        assertThat(refundBlock()).isTrue();
        assertThat(text("""
            SELECT CONCAT(actor_id, ':', from_status, ':', to_status) FROM work_events
            WHERE job_id = ? AND type = 'JOB_IMPOSSIBLE'
            """, jobId)).isEqualTo(admin.id() + ":TEST_FAILED:IMPOSSIBLE");
        // 고객(워크스페이스 소유자)에게 안내 알림 1건. 사유는 알림에 들어가지 않음
        assertThat(text("""
            SELECT CONCAT(type, ':', target_type, ':', target_id) FROM notifications WHERE member_id = ?
            """, customer.memberId)).isEqualTo("PRODUCTION_IMPOSSIBLE:PRODUCTION_JOB:" + jobId);
        // 판정만으로는 돈이 움직이지 않음: 결제는 그대로 PAID
        assertThat(text("SELECT status FROM payments WHERE id = ?", paymentId)).isEqualTo("PAID");
    }

    @Test
    void 이미_판정한_작업을_다시_판정하면_거절하고_환불_요청은_1건뿐이다() {
        service.judge(admin, jobId, "자료 손상");

        assertError(() -> service.judge(admin, jobId, "자료 손상"), CommonErrorCode.INVALID_STATE);
        assertThat(text("SELECT COUNT(*) FROM refund_requests WHERE bot_id = ?", customer.botId)).isEqualTo("1");
    }

    @Test
    void 완료된_작업은_판정할_수_없다() {
        setJobStatus("COMPLETED");

        assertError(() -> service.judge(admin, jobId, "사유"), CommonErrorCode.INVALID_STATE);
        assertThat(jobRow("status")).isEqualTo("COMPLETED");
    }

    @Test
    void 결제_전_작업은_판정할_수_없다() {
        jdbc.update("UPDATE production_jobs SET paid_payment_id = NULL WHERE id = ?", jobId);

        assertError(() -> service.judge(admin, jobId, "사유"), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 고객은_판정할_수_없다() {
        LoginUser client = new LoginUser(insertMember("CLIENT"), Role.CLIENT);

        assertError(() -> service.judge(client, jobId, "사유"), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void 다른_운영자가_담당이면_판정할_수_없다() {
        LoginUser other = new LoginUser(insertMember("ADMIN"), Role.ADMIN);
        service.judge(admin, jobId, "자료 손상"); // 판정하면서 이 운영자가 담당으로 배정됨
        service.withdraw(admin, jobId, "다시 확인");

        assertError(() -> service.judge(other, jobId, "사유"), SupportErrorCode.ROOM_ASSIGNED_TO_OTHER);
    }

    @Test
    void PG_시작_전_철회면_판정_전_상태로_돌아가고_요청이_끝나고_차단이_풀린다() {
        ImpossibleView judged = service.judge(admin, jobId, "자료 손상");

        var view = service.withdraw(admin, jobId, "자료를 다시 받음");

        assertThat(view.status()).isEqualTo(ProductionJobStatus.TEST_FAILED);
        assertThat(jobRow("status")).isEqualTo("TEST_FAILED");
        assertThat(jobRow("resume_status")).isNull();
        assertThat(text("SELECT status FROM refund_requests WHERE id = ?", Long.valueOf(judged.refundRequestId())))
            .isEqualTo("WITHDRAWN");
        assertThat(refundBlock()).isFalse();
        assertThat(text("SELECT COUNT(*) FROM notifications WHERE member_id = ? AND type = 'PRODUCTION_IMPOSSIBLE'",
            customer.memberId)).isEqualTo("2"); // 판정 안내 + 철회 안내
        assertThat(text("""
            SELECT CONCAT(from_status, ':', to_status) FROM work_events
            WHERE job_id = ? AND type = 'JOB_IMPOSSIBLE_WITHDRAWN'
            """, jobId)).isEqualTo("IMPOSSIBLE:TEST_FAILED");
    }

    @Test
    void 판정하지_않은_작업은_철회할_수_없다() {
        assertError(() -> service.withdraw(admin, jobId, "사유"), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void PG가_시작되어_환불_중이면_철회할_수_없다() {
        service.judge(admin, jobId, "자료 손상");
        setJobStatus("REFUNDING"); // PG 시작을 SQL로 흉내냄
        entityManager.clear(); // 같은 트랜잭션의 옛 작업 정보를 버리고 DB 값을 다시 읽게 함 (실제 서버는 요청마다 트랜잭션이 따로)

        assertError(() -> service.withdraw(admin, jobId, "사유"), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 철회한_뒤_다시_판정하면_새_회차로_새_환불_요청이_생긴다() {
        ImpossibleView first = service.judge(admin, jobId, "자료 손상");
        service.withdraw(admin, jobId, "자료 다시 받음");

        ImpossibleView second = service.judge(admin, jobId, "다시 확인해도 불가");

        assertThat(second.refundRequestId()).isNotEqualTo(first.refundRequestId());
        assertThat(jobRow("impossible_round")).isEqualTo("2");
        assertThat(text("SELECT COUNT(*) FROM refund_requests WHERE bot_id = ?", customer.botId)).isEqualTo("2");
        assertThat(refundBlock()).isTrue();
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private void setJobStatus(String status) {
        jdbc.update("UPDATE production_jobs SET status = ? WHERE id = ?", status, jobId);
    }

    private String jobRow(String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM production_jobs WHERE id = ?", String.class, jobId);
    }

    private boolean refundBlock() {
        return Boolean.TRUE.equals(
            jdbc.queryForObject("SELECT refund_block FROM bots WHERE id = ?", Boolean.class, customer.botId));
    }

    private String text(String sql, Object... args) {
        return jdbc.queryForObject(sql, String.class, args);
    }

    private long insertMember(String role) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
            "https://accounts.google.com", UUID.randomUUID().toString(), role.toLowerCase() + "@example.com", role);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
