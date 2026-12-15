package com.ragdesk.platform.account.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// PUT /api/v1/me/profile 요청 (API-02-05: email, name, phone 모두 필수)
// 길이 상한은 members 컬럼 크기와 같음. 형식 오류는 400 VALIDATION_FAILED + fieldErrors
public record ProfileRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Size(max = 32) @Pattern(regexp = PHONE_PATTERN) String phone) {

    // 국내 번호, 하이픈 선택 (010-1234-5678, 0212345678). PATCH(ProfileUpdateRequest)도 같은 형식 사용
    public static final String PHONE_PATTERN = "^0\\d{1,2}-?\\d{3,4}-?\\d{4}$";
}
