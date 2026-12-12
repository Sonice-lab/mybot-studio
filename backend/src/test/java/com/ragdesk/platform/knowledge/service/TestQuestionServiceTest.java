package com.ragdesk.platform.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.application.service.SubmissionQuestionEditService;
import com.ragdesk.platform.application.service.SubmissionQuestionEditService.QuestionEditContext;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import org.mockito.InOrder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.TestQuestionRequest;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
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

// 고객 테스트 질문 저장·조회·운영자 수정 (#57 saveCustomerQuestions, findForTest, updateQuestions). 실제 MySQL 사용, Docker 필요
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

    @MockitoBean
    private SubmissionQuestionEditService submissionQuestionEditService;

    @MockitoBean
    private RoomAssignmentService roomAssignmentService;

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

    @Test
    void 제출본_질문은_ID_오름차순으로_꺼진_질문까지_반환한다() {
        List<String> questions = List.of(
            "배송 기간은?", "환불 되나요?", "영업시간은?", "주차 되나요?", "예약 방법은?"
        );
        testQuestionService.saveCustomerQuestions(submissionId, memberId, questions);

        TestQuestion disabled = testQuestionRepository.findBySubmissionId(submissionId).stream()
            .filter(question -> question.getText().equals("영업시간은?"))
            .findFirst()
            .orElseThrow();
        disabled.changeEnabled(false);

        List<TestQuestionView> found =
            testQuestionService.findSubmissionQuestions(submissionId);

        assertThat(found).extracting(TestQuestionView::text)
            .containsExactlyElementsOf(questions);
        assertThat(found.stream().map(question -> Long.parseLong(question.id())).toList())
            .isSorted();
        assertThat(found).filteredOn(question -> !question.enabled())
            .extracting(TestQuestionView::id)
            .containsExactly(disabled.getId().toString());
        assertThat(found).allSatisfy(question -> {
            assertThat(question.kind()).isEqualTo(TestQuestionKind.CUSTOMER);
            assertThat(question.expectedPages()).isNull();
        });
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

    // ===== updateQuestions (운영자 수정, API-03-08) =====
    // setUp 제출본의 page_count가 3이라 PAGE_COUNT도 3

    private static final int PAGE_COUNT = 3;

    @Test
    void 기존_질문의_글과_기대_페이지를_고친다() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);

        List<TestQuestionView> result = update(req(target.getId(), "배송은 며칠 걸리나요?", TestQuestionKind.CUSTOMER, List.of(2, 3), true));

        assertThat(result).hasSize(7);
        TestQuestionView changed = result.stream().filter(v -> v.id().equals(String.valueOf(target.getId()))).findFirst().orElseThrow();
        assertThat(changed.text()).isEqualTo("배송은 며칠 걸리나요?");
        assertThat(changed.expectedPages()).containsExactly(2, 3);
    }

    // 요청에 없는 기존 질문 7개는 그대로 두고 새 질문만 추가됨
    @Test
    void id_없는_질문은_새로_추가되고_작성자는_수정한_운영자다() {
        saveReady(submissionId);
        Long adminId = insertAdmin();

        List<TestQuestionView> result = update(adminId, req(null, "주말에도 배송되나요?", TestQuestionKind.CUSTOMER, List.of(1), true));

        assertThat(result).hasSize(8);
        TestQuestion added = testQuestionRepository.findBySubmissionId(submissionId).stream()
                .filter(q -> q.getText().equals("주말에도 배송되나요?")).findFirst().orElseThrow();
        assertThat(added.getAuthorId()).isEqualTo(adminId);
        assertThat(added.getKind()).isEqualTo(TestQuestionKind.CUSTOMER);
    }

    // 삭제 대신 끄기: 끈 질문도 응답 목록에는 남아 있음
    @Test
    void 질문을_끄면_지우지_않고_enabled_false로_남는다() {
        saveReady(submissionId);
        saveCustomers(submissionId, 1); // 고객 6개 → 하나 꺼도 5개라 규칙 통과
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);

        List<TestQuestionView> result = update(req(target.getId(), target.getText(), TestQuestionKind.CUSTOMER, null, false));

        assertThat(result).hasSize(8);
        assertThat(result).filteredOn(v -> v.id().equals(String.valueOf(target.getId())))
                .singleElement().extracting(TestQuestionView::enabled).isEqualTo(false);
    }

    @Test
    void 끈_뒤_켜진_고객_질문이_4개면_VALIDATION_FAILED() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);

        assertUpdateFails(req(target.getId(), target.getText(), TestQuestionKind.CUSTOMER, null, false));
    }

    @Test
    void 기대_페이지가_PDF_쪽수를_넘으면_VALIDATION_FAILED() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);

        assertUpdateFails(req(target.getId(), target.getText(), TestQuestionKind.CUSTOMER, List.of(PAGE_COUNT + 1), true));
    }

    @Test
    void 범위_밖_질문이_3개가_되면_VALIDATION_FAILED() {
        saveReady(submissionId);

        assertUpdateFails(req(null, "로또 번호 알려줘", TestQuestionKind.OUTSIDE, null, true));
    }

    @Test
    void 범위_밖_질문을_꺼서_1개가_되면_VALIDATION_FAILED() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.OUTSIDE);

        assertUpdateFails(req(target.getId(), target.getText(), TestQuestionKind.OUTSIDE, null, false));
    }

    @Test
    void 범위_밖_질문에_기대_페이지를_넣으면_VALIDATION_FAILED() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.OUTSIDE);

        assertUpdateFails(req(target.getId(), target.getText(), TestQuestionKind.OUTSIDE, List.of(1), true));
    }

    @Test
    void 기대_페이지_없는_고객_질문을_추가하면_VALIDATION_FAILED() {
        saveReady(submissionId);

        assertUpdateFails(req(null, "페이지 없는 질문", TestQuestionKind.CUSTOMER, null, true));
    }

    @Test
    void 새_질문_글이_비어_있으면_VALIDATION_FAILED() {
        saveReady(submissionId);

        assertUpdateFails(req(null, "   ", TestQuestionKind.CUSTOMER, List.of(1), true));
    }

    // 먼저 저장하면 DB NOT NULL 오류(500)가 나던 경우
    @Test
    void 새_질문_글이_null이면_VALIDATION_FAILED() {
        saveReady(submissionId);

        assertUpdateFails(req(null, null, TestQuestionKind.CUSTOMER, List.of(1), true));
    }

    @Test
    void 질문_id가_숫자가_아니면_VALIDATION_FAILED() {
        saveReady(submissionId);

        assertUpdateFails(new TestQuestionRequest("abc", "질문", TestQuestionKind.CUSTOMER, List.of(1), true));
    }

    // 남의 제출본 질문 id를 보내 고치려는 경우 → 거절되고 그 질문은 그대로
    @Test
    void 다른_제출본의_질문_id면_VALIDATION_FAILED() {
        Long otherSubmissionId = insertSubmission(2);
        saveReady(submissionId);
        saveReady(otherSubmissionId);
        TestQuestion others = testQuestionRepository.findBySubmissionId(otherSubmissionId).get(0);
        String originalText = others.getText();

        assertUpdateFails(req(others.getId(), "몰래 고친 질문", others.getKind(), null, true));
        assertThat(others.getText()).isEqualTo(originalText);
    }

    // ===== editByAdmin (#34·#41 계약과 묶은 전체 흐름) =====
    // 계약 구현은 #34·#41 담당이라 가짜로 바꿔 끼우고, 부르는 순서·전달 값·실패 시 멈춤만 확인

    private static final long ROOM_ID = 31L;
    private static final long JOB_ID = 41L;

    @Test
    void 정해진_순서로_계약을_부르고_잠금_뒤_재조회한_pageCount를_쓴다() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);
        // 잠금 전 조회는 1쪽, 잠금 뒤 재조회는 3쪽 → 3쪽 입력이 통과하면 잠금 뒤 값을 쓴 것
        given(submissionQuestionEditService.findForQuestionEdit(submissionId))
                .willReturn(new QuestionEditContext(ROOM_ID, JOB_ID, 1), new QuestionEditContext(ROOM_ID, JOB_ID, 3));
        LoginUser admin = new LoginUser(memberId, Role.ADMIN);

        List<TestQuestionView> result = testQuestionService.editByAdmin(admin, submissionId,
                List.of(req(target.getId(), target.getText(), TestQuestionKind.CUSTOMER, List.of(3), true)));

        assertThat(result).hasSize(7);
        InOrder order = inOrder(submissionQuestionEditService, roomAssignmentService);
        order.verify(submissionQuestionEditService).findForQuestionEdit(submissionId);
        order.verify(roomAssignmentService).claimForAction(admin, ROOM_ID);
        order.verify(submissionQuestionEditService).lockJob(JOB_ID);
        order.verify(submissionQuestionEditService).findForQuestionEdit(submissionId);
        order.verify(submissionQuestionEditService).increaseQuestionRevision(submissionId);
    }

    @Test
    void 다른_운영자_담당이면_잠그지도_고치지도_않고_버전도_그대로() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);
        String originalText = target.getText();
        given(submissionQuestionEditService.findForQuestionEdit(submissionId))
                .willReturn(new QuestionEditContext(ROOM_ID, JOB_ID, PAGE_COUNT));
        willThrow(new BusinessException(CommonErrorCode.INVALID_STATE))
                .given(roomAssignmentService).claimForAction(any(), eq(ROOM_ID));

        assertThatThrownBy(() -> testQuestionService.editByAdmin(new LoginUser(memberId, Role.ADMIN), submissionId,
                List.of(req(target.getId(), "바꾸려던 질문", TestQuestionKind.CUSTOMER, null, true))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
        assertThat(target.getText()).isEqualTo(originalText);
        verify(submissionQuestionEditService, never()).lockJob(any());
        verify(submissionQuestionEditService, never()).increaseQuestionRevision(any());
    }

    // 잠금 사이에 상태가 바뀌어 재조회가 409를 던지는 경우
    @Test
    void 잠금_뒤_재검증이_409면_고치지_않고_버전도_그대로() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);
        String originalText = target.getText();
        given(submissionQuestionEditService.findForQuestionEdit(submissionId))
                .willReturn(new QuestionEditContext(ROOM_ID, JOB_ID, PAGE_COUNT))
                .willThrow(new BusinessException(CommonErrorCode.INVALID_STATE));

        assertThatThrownBy(() -> testQuestionService.editByAdmin(new LoginUser(memberId, Role.ADMIN), submissionId,
                List.of(req(target.getId(), "바꾸려던 질문", TestQuestionKind.CUSTOMER, null, true))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
        assertThat(target.getText()).isEqualTo(originalText);
        verify(submissionQuestionEditService, never()).increaseQuestionRevision(any());
    }

    @Test
    void 질문_검증이_400이면_버전을_올리지_않는다() {
        saveReady(submissionId);
        TestQuestion target = firstOf(TestQuestionKind.CUSTOMER);
        given(submissionQuestionEditService.findForQuestionEdit(submissionId))
                .willReturn(new QuestionEditContext(ROOM_ID, JOB_ID, PAGE_COUNT));

        assertThatThrownBy(() -> testQuestionService.editByAdmin(new LoginUser(memberId, Role.ADMIN), submissionId,
                List.of(req(target.getId(), target.getText(), TestQuestionKind.CUSTOMER, List.of(PAGE_COUNT + 1), true))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.VALIDATION_FAILED);
        verify(submissionQuestionEditService, never()).increaseQuestionRevision(any());
    }

    private List<TestQuestionView> update(TestQuestionRequest... requests) {
        return update(memberId, requests);
    }

    private List<TestQuestionView> update(Long actorId, TestQuestionRequest... requests) {
        return testQuestionService.updateQuestions(submissionId, actorId, PAGE_COUNT, List.of(requests));
    }

    private void assertUpdateFails(TestQuestionRequest... requests) {
        assertThatThrownBy(() -> update(requests))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.VALIDATION_FAILED);
    }

    private TestQuestionRequest req(Long id, String text, TestQuestionKind kind, List<Integer> pages, boolean enabled) {
        return new TestQuestionRequest(id == null ? null : String.valueOf(id), text, kind, pages, enabled);
    }

    private TestQuestion firstOf(TestQuestionKind kind) {
        return testQuestionRepository.findBySubmissionId(submissionId).stream()
                .filter(q -> q.getKind() == kind).findFirst().orElseThrow();
    }

    private Long insertAdmin() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'ADMIN', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "admin@example.com");
        return lastId();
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
        q.changeExpectedPages(List.of(1),10);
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
