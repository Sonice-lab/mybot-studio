package com.ragdesk.platform.chatbot.dto;

// API-06-14 방문자 질문 요청. requestKey: 위젯이 질문마다 만드는 UUID (재요청 판별)
// 1차는 싱글 턴: 위젯이 보내는 context(이전 대화)는 선언하지 않아 받기만 하고 버림 (P1 #81)
// 길이·빈 값 검사는 토큰 검증 뒤에 해야 해서(상세설계 9장 순서) QuestionFacade에서 함
public record QuestionRequest(String requestKey, String question) {}
