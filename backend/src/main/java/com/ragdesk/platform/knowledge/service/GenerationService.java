package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;

public interface GenerationService {

    // 지식 생성 작업 등록 (#42). 결제 확정 트랜잭션 안에서 호출 (#38)
    // - 트랜잭션 밖에서 호출하면 예외
    // - 같은 job에 진행 중인 실행이 있으면 새로 만들지 않고 그 id 반환
    // 반환: 생성 실행(generation_runs) id
    Long enqueueGeneration(Long jobId, Long botId, Long submissionId);

    // 작업별 생성 실행 목록 (API-05-01). 최신순 30건, 운영자 확인은 컨트롤러에서 먼저
    // - cursor 형식 오류 → VALIDATION_FAILED (400)
    CursorPage<GenerationRunView> getRuns(Long jobId, String cursor);

    // 생성 재시도 (API-05-02, #45). 같은 설정·최신 제출본으로 새 attempt·새 후보 버전 등록. 실행은 커밋 뒤 백그라운드
    // - 담당 운영자가 아니면 409, 상담방·작업이 없으면 404
    // - 작업이 GENERATION_FAILED·TEST_FAILED가 아니면 INVALID_STATE (409)
    // - 이미 대기·진행 중인 실행이 있으면 새로 만들지 않고 그 실행을 돌려줌 (버튼 두 번 눌러도 1건)
    GenerationRunView retryGeneration(LoginUser loginUser, Long jobId);
}
