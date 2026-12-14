package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 생성 재시도 (API-05-02, #45): 새 attempt·새 후보 버전 등록, 허용 상태, 중복 방지. Docker 필요
// @Transactional: 테스트마다 롤백 → 커밋 뒤 백그라운드 생성도 돌지 않음
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class GenerationRetryTest {

    @Autowired GenerationService generationService;
    @Autowired GenerationRunRepository generationRunRepository;
    @Autowired ChatbotService chatbotService;
    @Autowired JdbcTemplate jdbc;

    private Long jobId;
    private Long firstRunId;
    private LoginUser admin;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "retry@example.com");
        Long memberId = lastId();
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'ADMIN', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "retry-admin@example.com");
        admin = new LoginUser(lastId(), Role.ADMIN);
        jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();
        Long botId = chatbotService.createCandidateBot(workspaceId);
        jdbc.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();
        jdbc.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                roomId, botId);
        jobId = lastId();
        jdbc.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        Long submissionId = lastId();
        firstRunId = generationService.enqueueGeneration(jobId, botId, submissionId);
        // 첫 생성이 실패로 끝난 상태
        jdbc.update("UPDATE generation_runs SET status = 'FAILED', running_slot = NULL WHERE id = ?", firstRunId);
        jdbc.update("UPDATE production_jobs SET status = 'GENERATION_FAILED', current_submission_id = ? WHERE id = ?",
                submissionId, jobId);
    }

    @Test
    void 생성_실패면_새_attempt와_새_후보_버전으로_등록한다() {
        GenerationRunView view = generationService.retryGeneration(admin, jobId);

        GenerationRun first = generationRunRepository.findById(firstRunId).orElseThrow();
        GenerationRun retry = generationRunRepository.findById(Long.valueOf(view.id())).orElseThrow();
        assertThat(view.status()).isEqualTo(GenerationRunStatus.QUEUED);
        assertThat(retry.getAttempt()).isEqualTo(2);
        assertThat(retry.getKnowledgeVersionId()).isNotEqualTo(first.getKnowledgeVersionId());
        // 작업 상태는 백그라운드 claim이 GENERATING으로 바꿈 (여기서는 그대로)
        assertThat(jobStatus()).isEqualTo("GENERATION_FAILED");
    }

    @Test
    void 테스트_미통과에서도_재시도할_수_있다() {
        jdbc.update("UPDATE production_jobs SET status = 'TEST_FAILED' WHERE id = ?", jobId);

        assertThat(generationService.retryGeneration(admin, jobId).status()).isEqualTo(GenerationRunStatus.QUEUED);
    }

    // 버튼을 두 번 눌러도 대기 중인 실행 1건만
    @Test
    void 두_번_눌러도_같은_실행을_돌려준다() {
        String first = generationService.retryGeneration(admin, jobId).id();
        String second = generationService.retryGeneration(admin, jobId).id();

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 실패나_미통과가_아니면_409() {
        jdbc.update("UPDATE production_jobs SET status = 'INSPECTION' WHERE id = ?", jobId);

        assertThatThrownBy(() -> generationService.retryGeneration(admin, jobId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    private String jobStatus() {
        return jdbc.queryForObject("SELECT status FROM production_jobs WHERE id = ?", String.class, jobId);
    }

    private Long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
