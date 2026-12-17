package com.ragdesk.platform.chatbot.dto;

import com.ragdesk.platform.statistics.entity.QuestionOutcome.Outcome;

// API-06-14 응답. 출처(citations)는 운영자 검수 전용이라 방문자에게는 없음
// ANSWERED: answer 있음, 1개 차감, 문의처 null
// FALLBACK·INSUFFICIENT_TOKEN·ERROR: answer null, 0개 차감, 문의처로 위젯(#50)이 안내 문구를 만듦
public record QuestionResponse(Outcome outcome, String answer, int chargedTokens, String contactText, String contactUrl) {

    public static QuestionResponse answered(String answer) {
        return new QuestionResponse(Outcome.ANSWERED, answer, 1, null, null);
    }

    public static QuestionResponse notAnswered(Outcome outcome, QuestionSnapshot snapshot) {
        return new QuestionResponse(outcome, null, 0, snapshot.contactText(), snapshot.contactUrl());
    }
}
