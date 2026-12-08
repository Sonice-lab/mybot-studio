package com.ragdesk.platform.knowledge.dto;

import com.ragdesk.platform.knowledge.entity.TestQuestionKind;

import java.util.List;

public record TestQuestionRequest (String id, String text, TestQuestionKind kind,
                                   List<Integer> expectedPages, boolean enabled){
}
