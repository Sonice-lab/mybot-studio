package com.ragdesk.platform.account.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// PATCH /api/v1/me/profile 요청 (API-02-07: email, name, phone 모두 선택)
// 보낸 칸만 바꿈 (null = 그대로). 보낸 칸은 PUT과 같은 형식 검사 + 공백만 있는 값 금지
public record ProfileUpdateRequest(
    @Pattern(regexp = NOT_BLANK, message = "공백만 입력할 수 없습니다.") @Email @Size(max = 254) String email,
    @Pattern(regexp = NOT_BLANK, message = "공백만 입력할 수 없습니다.") @Size(max = 100) String name,
    @Size(max = 32) @Pattern(regexp = ProfileRequest.PHONE_PATTERN, message = ProfileRequest.PHONE_MESSAGE) String phone) {

    // 공백이 아닌 글자가 하나라도 있어야 함. null은 검사하지 않음 (= 안 바꿈)
    static final String NOT_BLANK = "(?s).*\\S.*";
}
