package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ProductionJobGenerationServiceTest {

    @Autowired
    private ProductionJobGenerationService generationService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private TransactionTemplate separateTransaction;

    private Long memberId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
        separateTransaction = new TransactionTemplate(transactionManager);
        separateTransaction.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                    INSERT INTO members (issuer, subject, email, role, status)
                    VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')
                    """,
                "https://accounts.google.com",
                UUID.randomUUID().toString(),
                "generation-status@example.com");
            memberId = lastInsertedId();

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", memberId);
            workspaceId = lastInsertedId();

            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                    INSERT INTO support_rooms
                        (workspace_id, bot_id, type, status, last_activity_at)
                    VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))
                    """, workspaceId, botId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                    INSERT INTO production_jobs
                        (room_id, bot_id, kind, status, open_slot)
                    VALUES (?, ?, 'INITIAL', 'PAID', 1)
                    """, roomId, botId);
            jobId = lastInsertedId();
        });
    }

    @AfterEach
    void cleanUp() {
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update("DELETE FROM members WHERE id = ?", memberId);
        });
    }

    @ParameterizedTest
    @EnumSource(
        value = ProductionJobStatus.class,
        names = {"PAID", "GENERATION_FAILED"})
    void 생성_시작과_재시도는_GENERATING으로_저장된다(
        ProductionJobStatus initialStatus) {
        updateJobStatus(initialStatus);

        transaction.executeWithoutResult(status ->
            generationService.markGenerating(jobId));

        assertThat(readJobStatus()).isEqualTo("GENERATING");
    }

    @Test
    void 생성_성공은_TESTING으로_저장된다() {
        updateJobStatus(ProductionJobStatus.GENERATING);

        transaction.executeWithoutResult(status ->
            generationService.markTesting(jobId));

        assertThat(readJobStatus()).isEqualTo("TESTING");
    }

    @Test
    void 생성_실패는_GENERATION_FAILED로_저장된다() {
        updateJobStatus(ProductionJobStatus.GENERATING);

        transaction.executeWithoutResult(status ->
            generationService.markGenerationFailed(jobId));

        assertThat(readJobStatus()).isEqualTo("GENERATION_FAILED");
    }

    @Test
    void 작업이_없으면_RESOURCE_NOT_FOUND가_발생한다() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
            generationService.markGenerating(-1L)))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    @Test
    void 환불_중인_작업은_INVALID_STATE가_발생하고_상태가_유지된다() {
        updateJobStatus(ProductionJobStatus.REFUNDING);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status ->
            generationService.markGenerating(jobId)))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode())
                    .isEqualTo(CommonErrorCode.INVALID_STATE));

        assertThat(readJobStatus()).isEqualTo("REFUNDING");
    }

    @Test
    void 호출자가_롤백하면_이미_SQL로_반영된_상태도_되돌아간다() {
        transaction.executeWithoutResult(status -> {
            generationService.markGenerating(jobId);

            entityManager.flush();
            assertThat(readJobStatus()).isEqualTo("GENERATING");

            status.setRollbackOnly();
        });

        assertThat(readJobStatus()).isEqualTo("PAID");
    }

    @Test
    void 먼저_조회한_PAID보다_잠금_시점의_REFUNDING을_기준으로_판단한다() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            ProductionJob cachedJob = entityManager.find(ProductionJob.class, jobId);
            assertThat(cachedJob.getStatus()).isEqualTo(ProductionJobStatus.PAID);

            separateTransaction.executeWithoutResult(otherStatus ->
                updateJobStatus(ProductionJobStatus.REFUNDING));

            generationService.markGenerating(jobId);
        })).isInstanceOfSatisfying(BusinessException.class, exception ->
            assertThat(exception.errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE));

        assertThat(readJobStatus()).isEqualTo("REFUNDING");
    }

    private void updateJobStatus(ProductionJobStatus status) {
        jdbcTemplate.update(
            "UPDATE production_jobs SET status = ? WHERE id = ?",
            status.name(),
            jobId);
    }

    private String readJobStatus() {
        return jdbcTemplate.queryForObject(
            "SELECT status FROM production_jobs WHERE id = ?",
            String.class,
            jobId);
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
