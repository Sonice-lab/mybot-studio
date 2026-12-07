package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.TestQuestion;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.repository.TestQuestionRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 고객 테스트 질문 저장·조회 계약 (#57 saveCustomerQuestions, findForTest). 실제 MySQL 사용, Docker 필요
// @Transactional: 테스트마다 롤백 + saveCustomerQuestions(MANDATORY)가 요구하는 트랜잭션 제공
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TestQuestionServiceTest {

    @Autowired
    private TestQuestionService testQuestionService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private TestQuestionRepository testQuestionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long memberId;
    private Long submissionId;

    // FK 때문에 회원 → 워크스페이스 → 챗봇 → 상담방 → 제작 작업 → 제출 자료 순서로 넣음 (GenerationServiceTest와 같음)
    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        memberId = lastId();
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        Long workspaceId = lastId();

        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update(
                "INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        Long roomId = lastId();

        jdbcTemplate.update(
                "INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (?, ?, 'INITIAL', 'PAID')",
                roomId, botId);
        Long jobId = lastId();

        jdbcTemplate.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        submissionId = lastId();
    }

    @Test
    void 질문_5개를_저장하면_고객_질문_5건이_생긴다() {
        testQuestionService.saveCustomerQuestions(submissionId, memberId,
                List.of("배송 기간은?", "환불 되나요?", "영업시간은?", "주차 되나요?", "예약 방법은?"));

        List<TestQuestion> saved = testQuestionRepository.findAll().stream()
                .filter(q -> q.getSubmissionId().equals(submissionId))
                .toList();
        assertThat(saved).hasSize(5);
        assertThat(saved).allSatisfy(q -> {
            assertThat(q.getAuthorId()).isEqualTo(memberId);
            assertThat(q.getKind()).isEqualTo(TestQuestionKind.CUSTOMER);
            assertThat(q.isEnabled()).isTrue();
            assertThat(q.getExpectedPages()).isNull();
        });
    }

    @Test
    void 질문이_4개면_VALIDATION_FAILED() {
        assertValidationFailed(List.of("1", "2", "3", "4"));
    }

    @Test
    void 빈_질문이_섞여_있으면_VALIDATION_FAILED() {
        assertValidationFailed(List.of("1", "2", "3", "4", "   "));
    }

    // 트랜잭션을 끄고 호출 → DB에 닿기 전에 예외라 재료 id는 의미 없음
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 트랜잭션_밖에서_호출하면_예외() {
        assertThatThrownBy(() -> testQuestionService.saveCustomerQuestions(1L, 1L, List.of("1", "2", "3", "4", "5")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    // ===== findForTest =====

    @Test
    void 준비된_질문_7개를_돌려준다() {
        saveReady(submissionId);

        List<TestQuestion> found = testQuestionService.findForTest(submissionId);

        assertThat(found).hasSize(7);
        assertThat(found).filteredOn(q -> q.getKind() == TestQuestionKind.CUSTOMER).hasSize(5);
        assertThat(found).filteredOn(q -> q.getKind() == TestQuestionKind.OUTSIDE).hasSize(2);
    }

    // 끈 질문이 빠지는지 보려고 고객 질문 1개를 더 넣고 끔 → 켜진 7개만 나와야 함
    @Test
    void 꺼진_질문은_빼고_돌려준다() {
        saveReady(submissionId);
        TestQuestion off = customerWithPages(submissionId, "꺼진 질문");
        testQuestionRepository.saveAndFlush(off);
        jdbcTemplate.update("UPDATE test_questions SET enabled = false WHERE id = ?", off.getId());

        List<TestQuestion> found = testQuestionService.findForTest(submissionId);

        assertThat(found).hasSize(7);
        assertThat(found).extracting(TestQuestion::getId).doesNotContain(off.getId());
    }

    @Test
    void 다른_제출본의_질문은_섞이지_않는다() {
        Long otherSubmissionId = insertSubmission(2);
        saveReady(submissionId);
        saveReady(otherSubmissionId);

        List<TestQuestion> found = testQuestionService.findForTest(submissionId);

        assertThat(found).hasSize(7);
        assertThat(found).allSatisfy(q -> assertThat(q.getSubmissionId()).isEqualTo(submissionId));
    }

    // saveCustomerQuestions로 막 저장된 질문은 expectedPages가 null
    @Test
    void 기대_페이지_없는_고객_질문이_있으면_INVALID_STATE() {
        saveReady(submissionId);
        testQuestionRepository.saveAndFlush(TestQuestion.customer(submissionId, memberId, "페이지 미지정", Instant.now()));

        assertInvalidState();
    }

    @Test
    void 범위_밖_질문이_1개면_INVALID_STATE() {
        saveCustomers(submissionId, 5);
        saveOutsides(submissionId, 1);

        assertInvalidState();
    }

    @Test
    void 범위_밖_질문이_3개면_INVALID_STATE() {
        saveCustomers(submissionId, 5);
        saveOutsides(submissionId, 3);

        assertInvalidState();
    }

    @Test
    void 고객_질문이_4개면_INVALID_STATE() {
        saveCustomers(submissionId, 4);
        saveOutsides(submissionId, 2);

        assertInvalidState();
    }

    private void assertInvalidState() {
        assertThatThrownBy(() -> testQuestionService.findForTest(submissionId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    // 자동 테스트에 바로 쓸 수 있는 상태: 기대 페이지 있는 고객 질문 5개 + 범위 밖 2개
    private void saveReady(Long subId) {
        saveCustomers(subId, 5);
        saveOutsides(subId, 2);
    }

    private void saveCustomers(Long subId, int count) {
        for (int i = 1; i <= count; i++) {
            testQuestionRepository.save(customerWithPages(subId, "고객 질문 " + i));
        }
        testQuestionRepository.flush();
    }

    private void saveOutsides(Long subId, int count) {
        for (int i = 1; i <= count; i++) {
            testQuestionRepository.save(TestQuestion.outside(subId, memberId, "범위 밖 질문 " + i, Instant.now()));
        }
        testQuestionRepository.flush();
    }

    private TestQuestion customerWithPages(Long subId, String text) {
        TestQuestion q = TestQuestion.customer(subId, memberId, text, Instant.now());
        q.changeExpectedPages(List.of(1));
        return q;
    }

    // setUp의 제출본과 같은 제작 작업에 버전만 다르게 하나 더 넣음
    private Long insertSubmission(int version) {
        Long jobId = jdbcTemplate.queryForObject("SELECT job_id FROM submissions WHERE id = ?", Long.class, submissionId);
        jdbcTemplate.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, ?, ?, 'guide.pdf', 1000, 3, ?, '테스트 상점', '010-0000-0000', ?)
                """,
                jobId, version, UUID.randomUUID().toString(), new byte[32], memberId);
        return lastId();
    }

    private void assertValidationFailed(List<String> questions) {
        assertThatThrownBy(() -> testQuestionService.saveCustomerQuestions(submissionId, memberId, questions))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.VALIDATION_FAILED);
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
