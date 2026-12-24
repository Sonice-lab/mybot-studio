package com.ragdesk.platform.application.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import org.springframework.util.StringUtils;

// API-03-05 multipart 요청의 metadata JSON
public record SubmissionMetadata(
    @NotBlank(message = "사이트명을 입력해 주세요.")
    @Size(max = 200, message = "사이트명은 200 자 이하여야 합니다.")
    String siteName,

    @Size(max = 500, message = "문의처 텍스트는 500 자 이하여야 합니다.")
    String contactText,

    @Size(max = 2048, message = "문의처 URL은 2048 자 이하여야 합니다.")
    String contactUrl,

    @NotNull(message = "테스트 질문을 입력해 주세요.")
    @Size(min = 5, message = "테스트 질문은 5개 이상이어야 합니다.")
    List<@NotBlank(message = "테스트 질문은 비워 둘 수 없습니다.") String> testQuestions
) {

    @JsonIgnore
    @AssertTrue(message = "문의처 텍스트 또는 URL을 하나 이상 입력해 주세요.")
    public boolean isContactProvided() {
        return StringUtils.hasText(contactText) || StringUtils.hasText(contactUrl);
    }

    @JsonIgnore
    @AssertTrue(message = "문의처 URL은 호스트가 있는 절대 HTTP 또는 HTTPS URL이어야 합니다.")
    public boolean isContactUrlValid() {
        if (!StringUtils.hasText(contactUrl)) {
            return true;
        }

        try {
            URI uri = URI.create(contactUrl.strip());
            return uri.getHost() != null
                && ("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
