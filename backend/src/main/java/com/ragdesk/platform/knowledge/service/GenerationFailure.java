package com.ragdesk.platform.knowledge.service;

// 생성 단계가 알고 있는 실패 (#42). code는 generation_runs.error_code(최대 64자)에 그대로 저장
public class GenerationFailure extends RuntimeException {

    private final String code;

    public GenerationFailure(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
