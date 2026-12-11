package com.ragdesk.platform.global.error;

import org.springframework.http.HttpStatus;

// 오류 코드 약속. 공통 코드는 CommonErrorCode, 업무 코드는 모듈마다 enum을 따로 만들어 구현합니다
// 예) payment 모듈: enum PaymentErrorCode implements ErrorCode { QUOTE_EXPIRED(HttpStatus.CONFLICT, "견적 유효기간이 만료되었습니다.") }
// 한 파일에 모두 모으지 않는 이유: 팀원 4명이 같은 enum에 동시에 추가하면 머지 충돌이 남
public interface ErrorCode {

    // 응답 JSON의 code 값 (enum 상수 이름 그대로, UPPER_SNAKE_CASE)
    String name();

    HttpStatus status();

    // 사용자에게 보여 줄 기본 문구. 스택트레이스·비밀값·다른 고객 정보를 넣지 않습니다
    String message();

}
