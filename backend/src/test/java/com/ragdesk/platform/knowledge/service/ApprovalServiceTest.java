package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.knowledge.KnowledgeErrorCode;
import com.ragdesk.platform.knowledge.dto.ApprovalView;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.support.error.SupportErrorCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 최초 승인 (#46, API-05-08): 재검증 → 챗봇 켜기 → 기본 토큰 100개 1번. Docker 필요, 트랜잭션은 실제로 커밋
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ApprovalServiceTest {

    @Autowired ApprovalService approvalService;
    @Autowired GenerationService generationService;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired TestRunRepository testRunRepository;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    // 준비 단계 커밋 때 실제 생성 실행이 끼어들지 않게
    @MockitoBean GenerationDispatcher generationDispatcher;

    private Long botId;
    private Long jobId;
    private Long submissionId;
    private Long versionId;
    private Long settingId;
    private Long adminId;
    private Long otherAdminId;
    private Long customerId;

    @BeforeEach
    void setUp() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Long memberId = insertMember("CLIENT");
            customerId = memberId;
            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            Long workspaceId = lastId();
            botId = chatbotService.createCandidateBot(workspaceId);
            jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                    workspaceId, botId);
            Long roomId = lastId();
            jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')", roomId, botId);
            jobId = lastId();
            jdbc.update("""
                    INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                             sha256, site_name, contact_text, submitted_by)
                    VALUES (?, 1, ?, 'guide.pdf', 1000, 10, ?, '테스트 상점', '010-0000-0000', ?)
                    """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
            submissionId = lastId();
            Long generationRunId = generationService.enqueueGeneration(jobId, botId, submissionId);
            versionId = generationRunRepository.findById(generationRunId).orElseThrow().getKnowledgeVersionId();
            jdbc.update("UPDATE knowledge_versions SET status = 'READY' WHERE id = ?", versionId);
            settingId = insertSetting(1);
            // 자동 테스트를 통과해 검수로 온 상태
            jdbc.update("UPDATE production_jobs SET status = 'INSPECTION', current_submission_id = ?, candidate_setting_id = ? WHERE id = ?",
                    submissionId, settingId, jobId);
            adminId = insertMember("ADMIN");
            otherAdminId = insertMember("ADMIN");
        });
    }

    @Test
    void 승인하면_챗봇이_켜지고_기본_토큰_100개를_받는다() {
        saveTestRun(true, questionRevision(), settingId);

        ApprovalView view = approvalService.approve(admin(adminId), jobId);

        assertThat(view.botId()).isEqualTo(String.valueOf(botId));
        assertThat(view.activeVersionId()).isEqualTo(String.valueOf(versionId));
        // F-GEN-010 "활성화": 발급 + 수동 활성 켬
        assertThat(jdbc.queryForObject("SELECT manual_enabled FROM bots WHERE id = ?", Boolean.class, botId)).isTrue();
        assertThat(jdbc.queryForMap("SELECT lifecycle, active_version_id, active_setting_id FROM bots WHERE id = ?", botId))
                .containsEntry("lifecycle", "ISSUED")
                .containsEntry("active_version_id", versionId)
                .containsEntry("active_setting_id", settingId);
        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(jdbc.queryForObject("SELECT assigned_admin_id FROM support_rooms WHERE bot_id = ?", Long.class, botId))
                .isEqualTo(adminId);
        // 작업 완료 처리 (#214 markCompleted): 상태·업무 이벤트·고객 알림
        assertThat(view.job().status()).isEqualTo(ProductionJobStatus.COMPLETED);
        assertThat(jobStatus()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForMap("SELECT actor_id, to_status FROM work_events WHERE job_id = ? AND type = 'JOB_COMPLETED'", jobId))
                .containsEntry("actor_id", adminId)
                .containsEntry("to_status", "COMPLETED");
        assertThat(completedNotifications()).isEqualTo(1);
    }

    @Test
    void 두_번째_승인은_409이고_토큰은_한_번만() {
        saveTestRun(true, questionRevision(), settingId);
        approvalService.approve(admin(adminId), jobId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), CommonErrorCode.INVALID_STATE);
        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(completedNotifications()).isEqualTo(1);
        assertThat(completedEvents()).isEqualTo(1);
    }

    @Test
    void 동시에_두_번_눌러도_한_번만_성공하고_토큰은_100개() throws Exception {
        saveTestRun(true, questionRevision(), settingId);
        CountDownLatch start = new CountDownLatch(1); // 둘 다 준비되면 한 번에 출발
        ExecutorService threads = Executors.newFixedThreadPool(2);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(threads.submit(() -> {
                start.await();
                try {
                    approvalService.approve(admin(adminId), jobId);
                    return true;
                } catch (BusinessException e) {
                    return false;
                }
            }));
        }
        start.countDown();
        int succeeded = 0;
        for (Future<Boolean> result : results) {
            succeeded += result.get() ? 1 : 0;
        }
        threads.shutdown();

        assertThat(succeeded).isEqualTo(1);
        assertThat(walletAvailable()).isEqualTo(100L);
        assertThat(completedNotifications()).isEqualTo(1);
        assertThat(completedEvents()).isEqualTo(1);
    }

    @Test
    void 최신_테스트가_불합격이면_거절하고_아무것도_바꾸지_않는다() {
        saveTestRun(false, questionRevision(), settingId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), KnowledgeErrorCode.TEST_NOT_PASSED);
        assertThat(jdbc.queryForObject("SELECT lifecycle FROM bots WHERE id = ?", String.class, botId)).isEqualTo("PROVISIONING");
        assertThat(walletAvailable()).isZero();
        assertThat(jobStatus()).isEqualTo("INSPECTION");
        assertThat(completedNotifications()).isZero();
    }

    @Test
    void 통과_뒤_질문이_바뀌면_과거_통과로는_승인하지_않는다() {
        saveTestRun(true, questionRevision(), settingId);
        jdbc.update("UPDATE submissions SET question_revision = question_revision + 1 WHERE id = ?", submissionId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), KnowledgeErrorCode.TEST_NOT_PASSED);
    }

    @Test
    void 통과_뒤_후보_설정이_바뀌면_승인하지_않는다() {
        saveTestRun(true, questionRevision(), settingId);
        Long newSetting = insertSetting(2);
        jdbc.update("UPDATE production_jobs SET candidate_setting_id = ? WHERE id = ?", newSetting, jobId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), KnowledgeErrorCode.TEST_NOT_PASSED);
    }

    @Test
    void 지식_버전이_READY가_아니면_승인하지_않는다() {
        saveTestRun(true, questionRevision(), settingId);
        jdbc.update("UPDATE knowledge_versions SET status = 'RETIRED' WHERE id = ?", versionId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), KnowledgeErrorCode.TEST_NOT_PASSED);
    }

    @Test
    void 다른_운영자가_담당이면_거절() {
        saveTestRun(true, questionRevision(), settingId);
        jdbc.update("UPDATE support_rooms SET assigned_admin_id = ? WHERE bot_id = ?", otherAdminId, botId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), SupportErrorCode.ROOM_ASSIGNED_TO_OTHER);
        assertThat(walletAvailable()).isZero();
    }

    @Test
    void 검수_단계가_아니면_409() {
        saveTestRun(true, questionRevision(), settingId);
        jdbc.update("UPDATE production_jobs SET status = 'TESTING' WHERE id = ?", jobId);

        assertError(() -> approvalService.approve(admin(adminId), jobId), CommonErrorCode.INVALID_STATE);
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private void saveTestRun(boolean passed, int questionRevision, Long setting) {
        Instant now = Instant.now();
        TestRun run = TestRun.builder()
                .jobId(jobId).knowledgeVersionId(versionId).settingId(setting)
                .questionRevision(questionRevision).questionSetSnapshot(List.of())
                .failedPages(0).totalPages(10).now(now)
                .build();
        run.start(now);
        run.complete(5, passed ? 5 : 0, 2, passed, now);
        testRunRepository.save(run);
    }

    private String jobStatus() {
        return jdbc.queryForObject("SELECT status FROM production_jobs WHERE id = ?", String.class, jobId);
    }

    private int completedNotifications() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = 'PRODUCTION_COMPLETED' AND member_id = ?",
                Integer.class, customerId);
    }

    private int completedEvents() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM work_events WHERE job_id = ? AND type = 'JOB_COMPLETED'", Integer.class, jobId);
    }

    private int questionRevision() {
        return jdbc.queryForObject("SELECT question_revision FROM submissions WHERE id = ?", Integer.class, submissionId);
    }

    private long walletAvailable() {
        List<Long> rows = jdbc.queryForList("SELECT available FROM token_wallets WHERE bot_id = ?", Long.class, botId);
        return rows.isEmpty() ? 0 : rows.getFirst();
    }

    private Long insertSetting(int revision) {
        jdbc.update("""
                INSERT INTO bot_settings (bot_id, revision, bot_name, site_name, contact_text, welcome, color, retrieval_config)
                VALUES (?, ?, '상담봇', '테스트 상점', '010-0000-0000', '안녕하세요', '#2563EB', '{}')
                """, botId, revision);
        return lastId();
    }

    private LoginUser admin(Long id) {
        return new LoginUser(id, Role.ADMIN);
    }

    private Long insertMember(String role) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), role.toLowerCase() + "@example.com", role);
        return lastId();
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
