package com.ragdesk.platform.chatbot.dto;

import com.ragdesk.platform.knowledge.service.QuestionRewriter.Turn;
import java.util.List;

// API-06-14 방문자 질문 요청. requestKey: 위젯이 질문마다 만드는 UUID (재요청 판별)
// context: 최근 문답 최대 5쌍, 오래된 것 → 최신 순 (#81). 없으면 싱글 턴
// 길이·빈 값 검사는 토큰 검증 뒤에 해야 해서(상세설계 9장 순서) QuestionFacade에서 함
public record QuestionRequest(String requestKey, String question, List<Turn> context) {}
