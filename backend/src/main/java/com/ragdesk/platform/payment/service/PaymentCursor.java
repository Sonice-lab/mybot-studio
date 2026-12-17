package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

/** 결제 목록에서 마지막으로 반환한 행의 위치. */
record PaymentCursor(Instant createdAt, long id) {

    String encode() {
        String value = createdAt + "|" + id;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static PaymentCursor decode(String cursor) {
        if (cursor == null) {
            return null;
        }

        try {
            String value = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = value.split("\\|", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException("invalid payment cursor");
            }

            Instant createdAt = Instant.parse(parts[0]);
            long id = Long.parseLong(parts[1]);
            if (id < 1) {
                throw new IllegalArgumentException("invalid payment cursor id");
            }
            return new PaymentCursor(createdAt, id);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
