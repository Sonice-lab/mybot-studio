package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.service.SubmissionQuestionEditService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.knowledge.dto.TestQuestionRequest;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
import com.ragdesk.platform.knowledge.entity.TestQuestion;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.repository.TestQuestionRepository;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TestQuestionServiceImpl implements TestQuestionService {

    private final Clock clock;
    private final TestQuestionRepository testQuestionRepository;
    private final SubmissionQuestionEditService submissionQuestionEditService;
    private final RoomAssignmentService roomAssignmentService;


    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveCustomerQuestions(Long submissionId, Long authorId, List<String> questions) {

        Instant now = clock.instant();
        List<TestQuestion> testQuestions = new ArrayList<>();
        if (questions == null || questions.size() < 5) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        for (String q : questions) {
            if (!StringUtils.hasText(q)) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
            testQuestions.add(TestQuestion.customer(submissionId, authorId, q, now));
        }
        testQuestionRepository.saveAll(testQuestions);
    }

    @Override
    public List<TestQuestionView> findSubmissionQuestions(Long submissionId) {
        return testQuestionRepository.findBySubmissionIdOrderByIdAsc(submissionId).stream()
            .map(TestQuestionView::from)
            .toList();
    }

    @Override
    public List<TestQuestion> findForTest(Long submissionId) {
        List<TestQuestion> testQuestions = testQuestionRepository.findBySubmissionIdAndEnabledTrue(submissionId);
        checkRules(testQuestions, CommonErrorCode.INVALID_STATE);
        return testQuestions;
    }

    @Transactional
    @Override
    public List<TestQuestionView> updateQuestions(Long submissionId, Long actorId, int pageCount, List<TestQuestionRequest> questions) {
        //받은값 맞는지확인
        if (submissionId == null || pageCount < 1) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        Map<Long, TestQuestion> byId = new HashMap<>();
        for (TestQuestion q : testQuestionRepository.findBySubmissionId(submissionId)) {
            byId.put(q.getId(), q);
        }

        for (TestQuestionRequest t : questions) {
            TestQuestion q;
            if (t.id() == null) {
                q = t.kind() == TestQuestionKind.OUTSIDE
                    ? TestQuestion.outside(submissionId, actorId, t.text(), clock.instant())
                    : TestQuestion.customer(submissionId, actorId, t.text(), clock.instant());
            } else {
                q = byId.get(parseId(t.id()));
                if (q == null) {
                    throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
                }
            }
            q.changeText(t.text());
            q.changeEnabled(t.enabled());
            if (t.expectedPages() != null) {
                if (q.getKind() == TestQuestionKind.OUTSIDE) {
                    throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
                }
                q.changeExpectedPages(t.expectedPages(), pageCount);
            }
            // 새 질문은 검증을 다 통과한 뒤 저장 — 먼저 저장하면 text가 null일 때 DB NOT NULL 오류(500)가 남
            if (t.id() == null) {
                testQuestionRepository.save(q);
            }
        }

        checkRules(testQuestionRepository.findBySubmissionIdAndEnabledTrue(submissionId),
            CommonErrorCode.VALIDATION_FAILED);

        return testQuestionRepository.findBySubmissionId(submissionId).stream()
            .map(TestQuestionView::from).toList();
    }

    @Transactional
    @Override
    public List<TestQuestionView> editByAdmin(LoginUser loginUser, Long submissionId, List<TestQuestionRequest> questions) {
        // 1. 수정 가능한 제출본인지 확인 + roomId 받기 (없으면 404, 수정 불가면 409). 잠금 전이라 roomId만 씀
        SubmissionQuestionEditService.QuestionEditContext found =
            submissionQuestionEditService.findForQuestionEdit(submissionId);
        // 2. 담당 운영자 확인·선점 (다른 운영자 담당이면 409) —  상담방 잠금
        roomAssignmentService.claimForAction(loginUser, found.roomId());
        // 3. 작업 잠금 후 같은 조건으로 재검증. 이후로는 잠금 뒤 값(locked)만 사용 — found는 낡았을 수 있음
        submissionQuestionEditService.lockJob(found.jobId());
        SubmissionQuestionEditService.QuestionEditContext locked =
            submissionQuestionEditService.findForQuestionEdit(submissionId);
        // 4. 질문 수정 + 규칙 검사
        List<TestQuestionView> result = updateQuestions(submissionId, loginUser.id(), locked.pageCount(), questions);
        // 5. 질문 버전 +1 (수정이 성공한 뒤에만)
        submissionQuestionEditService.increaseQuestionRevision(submissionId);
        return result;
    }

    // 화면이 보낸 문자열 id → Long. 숫자가 아니면 500이 아니라 400
    private Long parseId(String id) {
        try {
            return Long.valueOf(id);
        } catch (NumberFormatException e) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    private void checkRules(List<TestQuestion> testQuestions, ErrorCode error) {
        long customer = testQuestions.stream().filter(testQuestion -> testQuestion.getKind() == TestQuestionKind.CUSTOMER).count();
        long outside = testQuestions.stream().filter(testQuestion -> testQuestion.getKind() == TestQuestionKind.OUTSIDE).count();
        for (TestQuestion t : testQuestions) {
            if (t.getKind() == TestQuestionKind.CUSTOMER) {
                if (t.getExpectedPages() == null || t.getExpectedPages().isEmpty()) {
                    throw new BusinessException(error);
                }
            }
        }
        if (customer < 5 || outside != 2) {
            throw new BusinessException(error);
        }
    }


}
