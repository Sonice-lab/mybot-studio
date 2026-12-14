package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.application.service.ProductionJobTestQueryService.TestStartContext;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.knowledge.dto.TestQuestionRequest;
import com.ragdesk.platform.knowledge.entity.TestQuestion;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
class ProductionJobTestQueryServiceIntegrationTest {

    private static final int QUESTION_REVISION = 7;
    private static final int PAGE_COUNT = 3;
    private static final String ORIGINAL_QUESTION = "배송 기간은 얼마나 걸리나요?";
    private static final String UPDATED_QUESTION = "환불 신청은 어디에서 하나요?";

    @Autowired
    private ProductionJobTestQueryService productionJobTestQueryService;

    @Autowired
    private TestQuestionService testQuestionService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;
    private TransactionTemplate testStartTransaction;
    private TransactionTemplate questionEditTransaction;

    private Long customerId;
    private Long adminId;
    private Long workspaceId;
    private Long botId;
    private Long roomId;
    private Long jobId;
    private Long previousSubmissionId;
    private Long currentSubmissionId;
    private Long questionId;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);

        testStartTransaction = new TransactionTemplate(transactionManager);
        testStartTransaction.setIsolationLevel(
            TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        questionEditTransaction = new TransactionTemplate(transactionManager);
        questionEditTransaction.setPropagationBehavior(
            TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction.executeWithoutResult(status -> {
            customerId = insertMember(Role.CLIENT);
            adminId = insertMember(Role.ADMIN);

            jdbcTemplate.update(
                "INSERT INTO workspaces (member_id) VALUES (?)", customerId
            );
            workspaceId = lastInsertedId();
            botId = chatbotService.createCandidateBot(workspaceId);

            jdbcTemplate.update("""
                INSERT INTO support_rooms (
                    workspace_id, bot_id, type, status,
                    assigned_admin_id, last_activity_at
                )
                VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, UTC_TIMESTAMP(6))
                """, workspaceId, botId, adminId);
            roomId = lastInsertedId();

            jdbcTemplate.update("""
                INSERT INTO production_jobs (
                    room_id, bot_id, kind, status, open_slot
                )
                VALUES (?, ?, 'INITIAL', 'INSPECTION', 1)
                """, roomId, botId);
            jobId = lastInsertedId();

            previousSubmissionId = insertSubmission(1, 2, 1);
            currentSubmissionId = insertSubmission(2, QUESTION_REVISION, PAGE_COUNT);

            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_submission_id = ?
                WHERE id = ?
                """, currentSubmissionId, jobId);

            insertReadyQuestions();
        });
    }

    @AfterEach
    void cleanUp() {
        if (jobId == null) {
            return;
        }

        transaction.executeWithoutResult(status -> {
            jdbcTemplate.update("""
                DELETE question
                FROM test_questions question
                JOIN submissions submission ON submission.id = question.submission_id
                WHERE submission.job_id = ?
                """, jobId);

            jdbcTemplate.update("""
                UPDATE production_jobs
                SET current_submission_id = NULL
                WHERE id = ?
                """, jobId);

            jdbcTemplate.update("DELETE FROM submissions WHERE job_id = ?", jobId);
            jdbcTemplate.update("DELETE FROM production_jobs WHERE id = ?", jobId);
            jdbcTemplate.update("DELETE FROM support_assignments WHERE room_id = ?", roomId);
            jdbcTemplate.update("DELETE FROM support_rooms WHERE id = ?", roomId);
            jdbcTemplate.update("DELETE FROM bots WHERE id = ?", botId);
            jdbcTemplate.update("DELETE FROM workspaces WHERE id = ?", workspaceId);
            jdbcTemplate.update(
                "DELETE FROM members WHERE id IN (?, ?)", customerId, adminId
            );
        });
    }

    @Test
    void 작업을_잠그고_현재_제출본과_후보_설정_ID를_반환한다() {
        testStartTransaction.executeWithoutResult(status -> {
            TestStartContext initialContext =
                productionJobTestQueryService.lockAndReadForTestStart(jobId);

            assertThat(initialContext.candidateSettingId()).isNull();

            ProductionJob job = entityManager.find(ProductionJob.class, jobId);
            assertThat(entityManager.getLockMode(job))
                .isEqualTo(LockModeType.PESSIMISTIC_WRITE);

            jdbcTemplate.update("""
                INSERT INTO bot_settings (
                    bot_id, revision, bot_name, site_name, contact_text,
                    welcome, color, retrieval_config
                )
                VALUES (
                    ?, 1, '테스트 챗봇', '테스트 상점', '고객센터',
                    '안녕하세요.', '#123456', JSON_OBJECT()
                )
                """, botId);
            Long settingId = lastInsertedId();

            job.changeCandidateSetting(settingId);
            entityManager.flush();

            TestStartContext context =
                productionJobTestQueryService.lockAndReadForTestStart(jobId);

            assertThat(context).isEqualTo(new TestStartContext(
                jobId,
                botId,
                ProductionJobStatus.INSPECTION,
                currentSubmissionId,
                QUESTION_REVISION,
                PAGE_COUNT,
                settingId
            ));
            assertThat(context.currentSubmissionId()).isNotEqualTo(previousSubmissionId);

            status.setRollbackOnly();
        });
    }

    @Test
    void 후보_설정이_없으면_null을_반환하고_최신_질문과_버전을_함께_조회한다() {
        testStartTransaction.executeWithoutResult(status -> {
            Submission cachedSubmission =
                entityManager.find(Submission.class, currentSubmissionId);
            assertThat(cachedSubmission.getQuestionRevision()).isEqualTo(QUESTION_REVISION);

            // 시작 트랜잭션을 잠시 중단하고 실제 #57 질문 수정 서비스를 별도로 커밋한다.
            questionEditTransaction.executeWithoutResult(editStatus ->
                testQuestionService.editByAdmin(
                    new LoginUser(adminId, Role.ADMIN),
                    currentSubmissionId,
                    List.of(new TestQuestionRequest(
                        questionId.toString(),
                        UPDATED_QUESTION,
                        TestQuestionKind.CUSTOMER,
                        List.of(2),
                        true
                    ))
                )
            );

            // 먼저 읽은 엔티티에는 잠금 조회 전까지 이전 버전이 남아 있다.
            assertThat(cachedSubmission.getQuestionRevision()).isEqualTo(QUESTION_REVISION);

            TestStartContext context =
                productionJobTestQueryService.lockAndReadForTestStart(jobId);

            assertThat(context.currentSubmissionId()).isEqualTo(currentSubmissionId);
            assertThat(context.candidateSettingId()).isNull();
            assertThat(context.questionRevision()).isEqualTo(QUESTION_REVISION + 1);
            assertThat(cachedSubmission.getQuestionRevision()).isEqualTo(QUESTION_REVISION + 1);

            List<TestQuestion> questions =
                testQuestionService.findForTest(context.currentSubmissionId());

            assertThat(questions).hasSize(7);
            assertThat(questions)
                .filteredOn(question -> question.getId().equals(questionId))
                .singleElement()
                .satisfies(question -> {
                    assertThat(question.getText()).isEqualTo(UPDATED_QUESTION);
                    assertThat(question.getExpectedPages()).containsExactly(2);
                });
        });
    }

    private Long insertSubmission(int version, int revision, int pageCount) {
        jdbcTemplate.update("""
            INSERT INTO submissions (
                job_id, version, object_key, filename, size_bytes, page_count,
                sha256, site_name, contact_text, submitted_by, question_revision
            )
            VALUES (?, ?, ?, 'guide.pdf', 1000, ?, ?,
                    '테스트 상점', '고객센터', ?, ?)
            """,
            jobId,
            version,
            "submissions/" + UUID.randomUUID() + ".pdf",
            pageCount,
            new byte[32],
            customerId,
            revision
        );

        return lastInsertedId();
    }

    private void insertReadyQuestions() {
        for (int index = 1; index <= 5; index++) {
            String text = index == 1 ? ORIGINAL_QUESTION : "고객 질문 " + index;

            jdbcTemplate.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind, enabled, expected_pages
                )
                VALUES (?, ?, ?, 'CUSTOMER', TRUE, JSON_ARRAY(1))
                """, currentSubmissionId, text, customerId);

            if (index == 1) {
                questionId = lastInsertedId();
            }
        }

        for (int index = 1; index <= 2; index++) {
            jdbcTemplate.update("""
                INSERT INTO test_questions (
                    submission_id, text, author_id, kind, enabled
                )
                VALUES (?, ?, ?, 'OUTSIDE', TRUE)
                """, currentSubmissionId, "범위 밖 질문 " + index, adminId);
        }
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """,
            "https://accounts.google.com", subject, subject + "@example.com", role.name()
        );

        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
