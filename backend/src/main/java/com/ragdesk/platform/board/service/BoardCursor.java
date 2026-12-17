package com.ragdesk.platform.board.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

// 목록 cursor: 마지막 항목 id를 Base64url로 감싼 불투명 문자열 (token 모듈의 원장 목록과 같은 방식)
// 형식이 틀린 cursor는 400 VALIDATION_FAILED
final class BoardCursor {

    private BoardCursor() {
    }

    static String encode(long id) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    // cursor가 없으면(첫 페이지) null
    static Long decode(String cursor) {
        if (cursor == null) {
            return null;
        }
        try {
            long id = Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            if (id < 1) {
                throw new IllegalArgumentException("invalid board cursor");
            }
            return id;
        } catch (IllegalArgumentException e) { // NumberFormatException도 여기 포함
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
