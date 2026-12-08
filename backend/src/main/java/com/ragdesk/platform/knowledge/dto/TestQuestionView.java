package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.entity.TestQuestion;
import com.ragdesk.platform.knowledge.entity.TestQuestionKind;

import java.util.List;

public record TestQuestionView(
    String id,
    String text,
    TestQuestionKind kind,
    List<Integer> expectedPages,
    boolean enabled
) {
    public static TestQuestionView from(TestQuestion q) {
        return new TestQuestionView(
            String.valueOf(q.getId()),
            q.getText(),
            q.getKind(),
            q.getExpectedPages(),
            q.isEnabled());
    }

}
