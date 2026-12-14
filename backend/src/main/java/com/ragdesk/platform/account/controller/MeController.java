package com.ragdesk.platform.account.controller;

import com.ragdesk.platform.account.dto.ProfileUpdateRequest;
import org.springframework.web.bind.annotation.PatchMapping;
import com.ragdesk.platform.account.dto.MemberView;
import com.ragdesk.platform.account.dto.ProfileRequest;
import com.ragdesk.platform.account.service.ProfileService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 내 정보 API (API-02-04·05·07). 컨트롤러는 입력 검증·현재 사용자·응답 변환만 (상세설계 1장)
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final ProfileService profileService;

    public MeController(ProfileService profileService) {
        this.profileService = profileService;
    }

    // 로그인한 누구나. 비로그인은 SecurityConfig가 컨트롤러 전에 401
    @GetMapping
    public ApiResponse<MemberView> me(@AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(profileService.getMe(loginUser));
    }

    // 고객의 필수정보 입력 + 워크스페이스 생성. 형식 오류는 @Valid가 400 + fieldErrors로
    @PutMapping("/profile")
    public ApiResponse<MemberView> completeProfile(@AuthenticationPrincipal LoginUser loginUser,
                                                   @Valid @RequestBody ProfileRequest request) {
        return ApiResponse.of(profileService.completeProfile(loginUser, request));
    }

    // 고객 회원정보 수정 (API-02-07). 보낸 칸만 바꿈. 형식 오류는 @Valid가 400 + fieldErrors로
    @PatchMapping("/profile")
    public ApiResponse<MemberView> updateProfile(@AuthenticationPrincipal LoginUser loginUser,
                                                 @Valid @RequestBody ProfileUpdateRequest request) {
        return ApiResponse.of(profileService.updateProfile(loginUser, request));
    }

}
