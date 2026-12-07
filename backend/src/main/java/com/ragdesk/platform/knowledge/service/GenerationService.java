package com.ragdesk.platform.knowledge.service;

public interface GenerationService {

    // 지식 생성 작업 등록 (#42). 결제 확정 트랜잭션 안에서 호출 (#38)
    // - 트랜잭션 밖에서 호출하면 예외
    // - 같은 job에 진행 중인 실행이 있으면 새로 만들지 않고 그 id 반환
    // 반환: 생성 실행(generation_runs) id
    Long enqueueGeneration(Long jobId, Long botId, Long submissionId);
}
