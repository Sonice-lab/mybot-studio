package com.ragdesk.platform.application.service;

import org.springframework.stereotype.Service;

// 임시 구현: 빈이 없으면 주입하는 쪽(#57)에서 스프링이 뜨지 않아 둠. 실제 구현은 #34에서 이 파일에 채움
@Service
public class DefaultSubmissionQuestionEditService implements SubmissionQuestionEditService {

    @Override
    public QuestionEditContext findForQuestionEdit(Long submissionId) {
        throw new UnsupportedOperationException("#34에서 구현 예정");
    }

    @Override
    public void lockJob(Long jobId) {
        throw new UnsupportedOperationException("#34에서 구현 예정");
    }

    @Override
    public void increaseQuestionRevision(Long submissionId) {
        throw new UnsupportedOperationException("#34에서 구현 예정");
    }
}
