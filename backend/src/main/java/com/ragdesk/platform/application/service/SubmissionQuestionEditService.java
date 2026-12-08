package com.ragdesk.platform.application.service;

public interface SubmissionQuestionEditService {

    QuestionEditContext findForQuestionEdit(Long submissionId);

    void increaseQuestionRevision(Long submissionId);

    // 작업 행 잠금 (SELECT ... FOR UPDATE). #57 질문 수정과 #45 자동 테스트에서 함께 사용
    // 작업 없음 → 404 / 호출자 트랜잭션 안에서만 호출
    void lockJob(Long jobId);

    record QuestionEditContext(Long roomId, Long jobId, int pageCount) {}
}
