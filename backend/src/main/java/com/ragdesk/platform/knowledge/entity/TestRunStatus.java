package com.ragdesk.platform.knowledge.entity;

// 자동 테스트 실행 상태 (#45, 상세설계 7장)
// 실행이 끝났는지만 나타냄. 합격·불합격은 TestRun.passed에 따로 둠 (SUCCEEDED여도 불합격일 수 있음)
public enum TestRunStatus {
    QUEUED, // 대기
    RUNNING, // 실행중
    SUCCEEDED, // 끝까지 실행함 (합격 여부와 무관)
    FAILED // 검색 오류 등으로 끝내지 못함
}
