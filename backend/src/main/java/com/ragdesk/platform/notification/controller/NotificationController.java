package com.ragdesk.platform.notification.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.notification.dto.AcknowledgeRequest;
import com.ragdesk.platform.notification.dto.NotificationListView;
import com.ragdesk.platform.notification.dto.UnreadCountView;
import com.ragdesk.platform.notification.service.NotificationQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 알림 API (API-09-01 ~ 09-03, 고객·운영자 공통 M P0)
// 컨트롤러는 입력 검증·현재 사용자·응답 변환만 (상세설계 1장). 회원 상태 확인은 서비스에서
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationQueryService notificationQueryService;

    // API-09-01 GET /notifications?cursor=&limit=
    @GetMapping
    public ApiResponse<NotificationListView> list(@AuthenticationPrincipal LoginUser loginUser,
                                                  @RequestParam(required = false) String cursor,
                                                  @RequestParam(required = false) Integer limit) {
        return ApiResponse.of(notificationQueryService.list(loginUser, cursor, limit));
    }

    // API-09-02 GET /notifications/unread-count (30초 폴링)
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCountView> unreadCount(@AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.of(new UnreadCountView(notificationQueryService.unreadCount(loginUser)));
    }

    // API-09-03 POST /notifications/acknowledge → 204
    @PostMapping("/acknowledge")
    public ResponseEntity<Void> acknowledge(@AuthenticationPrincipal LoginUser loginUser,
                                            @Valid @RequestBody AcknowledgeRequest request) {
        notificationQueryService.acknowledge(loginUser, request.idsAsLong());
        return ResponseEntity.noContent().build();
    }
}
