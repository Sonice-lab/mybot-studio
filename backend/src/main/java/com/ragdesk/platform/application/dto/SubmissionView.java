package com.ragdesk.platform.application.dto;

import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.knowledge.dto.TestQuestionView;
import java.time.Instant;
import java.util.List;

public record SubmissionView(
    String id,
    String jobId,
    int version,
    String fileName,
    long sizeBytes,
    int pageCount,
    String siteName,
    String contactText,
    String contactUrl,
    List<TestQuestionView> testQuestions,
    Instant createdAt
) {

    public static SubmissionView from(
        Submission submission,
        List<TestQuestionView> testQuestions
    ) {
        return new SubmissionView(
            submission.getId().toString(),
            submission.getJobId().toString(),
            submission.getVersion(),
            submission.getFilename(),
            submission.getSizeBytes(),
            submission.getPageCount(),
            submission.getSiteName(),
            submission.getContactText(),
            submission.getContactUrl(),
            testQuestions,
            submission.getCreatedAt()
        );
    }
}
