package com.ragdesk.platform.global.external.payment;

// PG 결과 상태. 업무 규칙의 "확정 실패"와 "결과 미확정"을 구분하기 위해 셋으로 나눔
public enum PgStatus {

    // 성공 확정
    SUCCEEDED,
    // 실패 확정 → 유형별 재시도 규칙 적용
    FAILED,
    // 결과 미확정(시간 초과·응답 없음 등) → 임의 종료 금지, 대조만
    PENDING

}
