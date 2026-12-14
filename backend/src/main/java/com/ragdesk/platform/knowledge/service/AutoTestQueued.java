package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.service.AutoTestTx.Started;

// "재테스트 실행을 만들었다" 신호 (#45, API-05-06). 요청 트랜잭션이 커밋된 뒤 AutoTestDispatcher가 받아 채점
public record AutoTestQueued(Long jobId, Started started) {
}
