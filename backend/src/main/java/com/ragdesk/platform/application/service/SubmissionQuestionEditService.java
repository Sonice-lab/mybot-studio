package com.ragdesk.platform.application.service;

// #34 ↔ #57 질문 수정 연동 계약 (규격: 이수현, #34 댓글 합의)
// 호출 순서: findForQuestionEdit → claimForAction(actor, roomId) → 작업 잠금·수정 조건 재검증 → 질문 수정 → increaseQuestionRevision
// 모두 #57의 같은 쓰기 트랜잭션 안에서 호출
public interface SubmissionQuestionEditService {

    // 최신 제출본이면서 작업이 REVIEWING·PAID_REVISION_REVIEW·INSPECTION 중 하나일 때만 반환
    // - 제출본 없음 → RESOURCE_NOT_FOUND (404)
    // - 과거 제출본이거나 수정 불가 상태 → INVALID_STATE (409)
    QuestionEditContext findForQuestionEdit(Long submissionId);

    // 작업 행 잠금 (SELECT ... FOR UPDATE). #57 질문 수정(claimForAction 다음)과 #45 자동 테스트에서 함께 사용
    // - 잠그면서 DB 최신값으로 다시 읽기: 같은 트랜잭션에서 이미 읽어 둔 작업 엔티티가 있으면 JPA가 그 객체를 그대로 돌려주므로
    //   entityManager.refresh(job, PESSIMISTIC_WRITE) 등으로 갱신 → 이후 findForQuestionEdit 재호출이 최신 상태로 판단됨
    // - 작업 없음 → RESOURCE_NOT_FOUND (404)
    // - 호출자 트랜잭션 안에서만 호출 (잠금은 트랜잭션이 끝날 때 풀림)
    void lockJob(Long jobId);

    // 실제 질문 변경이 성공한 뒤 해당 제출본의 question_revision +1
    void increaseQuestionRevision(Long submissionId);

    // roomId: #41 claimForAction에 넘김 / pageCount: 정답 쪽수 검증용
    record QuestionEditContext(Long roomId, Long jobId, int pageCount) {}
}
