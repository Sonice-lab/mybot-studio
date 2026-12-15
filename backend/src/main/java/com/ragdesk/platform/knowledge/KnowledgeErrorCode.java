package com.ragdesk.platform.knowledge;

import com.ragdesk.platform.global.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum KnowledgeErrorCode implements ErrorCode {

    // 최초 승인 (#46, API-05-08): 최신 테스트가 미통과이거나, 통과 뒤 질문·지식·설정이 바뀜
    TEST_NOT_PASSED(HttpStatus.CONFLICT, "현재 후보로 자동 테스트를 통과해야 승인할 수 있습니다.");

    private final HttpStatus status;
    private final String message;

    KnowledgeErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String message() {
        return message;
    }
}
