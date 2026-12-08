package com.ragdesk.platform.application.service;

public interface SubmissionQuestionEditService {

    QuestionEditContext findForQuestionEdit(Long submissionId);

    void increaseQuestionRevision(Long submissionId);

    record QuestionEditContext(Long roomId, Long jobId, int pageCount) {}
}
