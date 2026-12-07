package com.ragdesk.platform.knowledge.service;

import java.util.List;

// 고객 테스트 질문 저장 (#57). 자료 제출 트랜잭션 안에서 호출 (#34)
// - 트랜잭션 밖에서 호출하면 예외
// - 질문 5개 미만이거나 빈 질문이 있으면 VALIDATION_FAILED
// - 모두 CUSTOMER, 기대 페이지 없음으로 저장
public interface TestQuestionService {
    void saveCustomerQuestions(Long submissionId, Long authorId, List<String> questions);
}
