package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.entity.TestQuestion;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;
import com.ragdesk.platform.knowledge.repository.TestQuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TestQuestionServiceImpl implements TestQuestionService {

    private final Clock clock;
    private final TestQuestionRepository testQuestionRepository;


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
    public List<TestQuestion> findForTest(Long submissionId) {
        List<TestQuestion> testQuestions = testQuestionRepository.findBySubmissionIdAndEnabledTrue(submissionId);
        long customer = testQuestions.stream().filter(testQuestion -> testQuestion.getKind() == TestQuestionKind.CUSTOMER).count();
        long outside = testQuestions.stream().filter(testQuestion -> testQuestion.getKind() == TestQuestionKind.OUTSIDE).count();
        for (TestQuestion t : testQuestions) {
            if (t.getKind() == TestQuestionKind.CUSTOMER) {
                if (t.getExpectedPages() == null || t.getExpectedPages().isEmpty()) {
                    throw new BusinessException(CommonErrorCode.INVALID_STATE);
                }
            }
        }
        if (customer < 5 || outside != 2) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        return testQuestions;
    }
}
