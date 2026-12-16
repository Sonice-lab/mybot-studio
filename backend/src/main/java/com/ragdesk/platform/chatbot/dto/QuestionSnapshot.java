package com.ragdesk.platform.chatbot.dto;

// 방문자 질문 1건에 고정할 활성 값 (#49). 답변 중에 설정이 바뀌어도 이 값으로 끝까지 처리
// contactText·contactUrl: 답하지 못했을 때 위젯(#50)이 보여 줄 공식 문의처 (둘 중 하나는 있음)
public record QuestionSnapshot(long knowledgeVersionId, long settingId, String contactText, String contactUrl) {}
