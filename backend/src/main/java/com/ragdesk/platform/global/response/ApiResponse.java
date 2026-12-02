package com.ragdesk.platform.global.response;

// 성공 응답 공통 형식: {"data": ...}
// BIGINT ID는 JSON 문자열로 보냅니다. 응답 DTO에서 String으로 바꿔 담습니다 (docs/conventions.md 6장)
// 본문이 없는 성공은 ResponseEntity.noContent()(204)를 씁니다
public record ApiResponse<T>(T data) {

    public static <T> ApiResponse<T> of(T data) {
        return new ApiResponse<>(data);
    }

}
