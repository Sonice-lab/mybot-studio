package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.knowledge.dto.TestQuestionRequest;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
import com.ragdesk.platform.knowledge.entity.TestQuestion;

import java.util.List;

// 고객 테스트 질문 저장 (#57). 자료 제출 트랜잭션 안에서 호출 (#34)
// - 트랜잭션 밖에서 호출하면 예외
// - 질문 5개 미만이거나 빈 질문이 있으면 VALIDATION_FAILED
// - 모두 CUSTOMER, 기대 페이지 없음으로 저장
public interface TestQuestionService {

    void saveCustomerQuestions(Long submissionId, Long authorId, List<String> questions);

    // 제출본의 질문을 ID 오름차순으로 반환하며, 꺼진 질문도 포함한다.
    // 제출본 접근 권한은 호출하는 쪽에서 확인한다.
    List<TestQuestionView> findSubmissionQuestions(Long submissionId);

    // 자동 테스트용 질문 조회 (#45). 켜진(enabled) 질문만 반환
    // - 켜진 고객 질문 5개 미만 → INVALID_STATE (409)
    // - 기대 페이지가 없는 켜진 고객 질문이 있음 → INVALID_STATE (409)
    // - 켜진 범위 밖 질문이 정확히 2개가 아님 → INVALID_STATE (409)
    List<TestQuestion> findForTest(Long submissionId);

    // 운영자 테스트 질문 수정 (#57, API-03-08). 호출자 트랜잭션 안에서 호출
    // - 검증 실패 → VALIDATION_FAILED (400)
    List<TestQuestionView> updateQuestions(Long submissionId, Long actorId, int pageCount, List<TestQuestionRequest> questions);

    // 운영자 테스트 질문 수정 전체 흐름 (#57, API-03-08). 한 쓰기 트랜잭션
    // findForQuestionEdit → claimForAction → lockJob·재조회 → updateQuestions → increaseQuestionRevision
    List<TestQuestionView> editByAdmin(LoginUser loginUser, Long submissionId, List<TestQuestionRequest> questions);
}
