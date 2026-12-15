package com.ragdesk.platform.application.dto;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

public record QuoteOfferRequest(
    @NotNull JsonNode submissionId,
    @NotNull JsonNode amount,
    @NotBlank String reason
) {

    public long submissionIdAsLong() {
        if (!submissionId.isTextual()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        String value = submissionId.asText();
        if (!value.matches("[0-9]+")) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        try {
            long id = Long.parseLong(value);
            if (id <= 0) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
            return id;
        } catch (NumberFormatException exception) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    public long amountInWon() {
        if (!amount.isIntegralNumber() || !amount.canConvertToLong()) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        long value = amount.asLong();
        if (value <= 0) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        return value;
    }
}
