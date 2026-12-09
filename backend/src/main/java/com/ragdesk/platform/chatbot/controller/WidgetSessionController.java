package com.ragdesk.platform.chatbot.controller;

import com.ragdesk.platform.chatbot.dto.WidgetSessionRequest;
import com.ragdesk.platform.chatbot.dto.WidgetSessionView;
import com.ragdesk.platform.chatbot.widget.WidgetSessionService;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

// 방문자 위젯 API — 로그인 없음, 위젯 보안 체인(SecurityConfig widgetSecurityFilterChain)이 처리
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/widget")
public class WidgetSessionController {

    private final WidgetSessionService widgetSessionService;

    // API-06-13. clientIp: prod는 forward-headers-strategy로 Nginx가 넘긴 실제 방문자 IP
    @PostMapping("/{publicId}/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WidgetSessionView> create(@PathVariable(name = "publicId") String publicId,
                                                 @Valid @RequestBody WidgetSessionRequest request,
                                                 HttpServletRequest httpRequest) {
        return ApiResponse.of(
            widgetSessionService.issue(publicId, request.parentOrigin(), httpRequest.getRemoteAddr()));
    }
}
