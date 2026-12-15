package com.ragdesk.platform.chatbot.controller;

import com.ragdesk.platform.chatbot.dto.QuestionRequest;
import com.ragdesk.platform.chatbot.dto.QuestionResponse;
import com.ragdesk.platform.chatbot.service.QuestionFacade;
import com.ragdesk.platform.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

// 방문자 질문 (#49) — 로그인 없음, 위젯 토큰(Authorization: Bearer)으로 확인. 위젯 보안 체인이 처리
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/widget")
public class WidgetQuestionController {

    private final QuestionFacade questionFacade;

    // API-06-14. 네 가지 결과(ANSWERED·FALLBACK·INSUFFICIENT_TOKEN·ERROR)는 모두 200 업무 결과
    @PostMapping("/{publicId}/questions")
    public ApiResponse<QuestionResponse> ask(@PathVariable(name = "publicId") String publicId,
                                             @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                             @RequestBody QuestionRequest request,
                                             HttpServletRequest httpRequest) {
        return ApiResponse.of(questionFacade.ask(publicId, authorization, httpRequest.getRemoteAddr(), request));
    }
}
