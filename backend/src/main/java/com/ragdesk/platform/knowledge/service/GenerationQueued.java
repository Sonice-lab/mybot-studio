package com.ragdesk.platform.knowledge.service;

// "생성 실행이 대기열에 들어갔다" 신호 (#42). enqueueGeneration이 보내고, 커밋 뒤 GenerationDispatcher가 받음
public record GenerationQueued(Long runId) {
}
