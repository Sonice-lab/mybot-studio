package com.ragdesk.platform.chatbot.widget;

import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

import java.time.Duration;
import java.nio.charset.StandardCharsets;

// API-06-11 loader.js · API-06-12 iframe HTML (루트 경로, 위젯 보안 체인이 처리)
// 오류도 HTML로 응답: 공통 처리기는 JSON이라, 브라우저가 HTML만 받겠다고 하면 응답을 못 만들고
// iframe 안에 JSON이 보이는 것도 방문자에게 맞지 않음
@RestController
public class WidgetFrameController {

    private static final MediaType HTML_UTF8 = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final ChatbotService chatbotService;

    // loader.js (classpath:widget/loader.js). static/에 두지 않음: 자동 서빙되면 캐시 헤더를 정할 수 없음
    private static final Resource LOADER = new ClassPathResource("widget/loader.js");
    private static final MediaType JAVASCRIPT_UTF8 = new MediaType("text", "javascript", StandardCharsets.UTF_8);

    // API-06-11. 글자 그대로 쓴 주소라 /widget/{publicId}보다 먼저 선택됨
    // 파일 이름이 고정이라 캐시는 짧게 (수정이 5분 안에 반영되게)
    @GetMapping("/widget/loader.js")
    public ResponseEntity<Resource> loader() {
        return ResponseEntity.ok()
            .contentType(JAVASCRIPT_UTF8)
            .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
            .body(LOADER);
    }

    public WidgetFrameController(ChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    // 운영 상태는 여기서 보지 않음 (세션 API가 409로 안내)
    @GetMapping("/widget/{publicId}")
    public ResponseEntity<String> frame(@PathVariable(name = "publicId") String publicId) {
        WidgetBotView bot;
        try {
            bot = chatbotService.findWidgetBot(publicId);
        } catch (BusinessException e) {
            if (e.errorCode() == CommonErrorCode.RESOURCE_NOT_FOUND) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(HTML_UTF8)
                    .cacheControl(CacheControl.noStore())
                    .body(WidgetFramePage.notFoundHtml());
            }
            throw e; // 그 밖의 오류는 공통 처리
        }
        return ResponseEntity.ok()
            .contentType(HTML_UTF8)
            .header("Content-Security-Policy", WidgetFramePage.contentSecurityPolicy(bot.allowedOrigins()))
            // 봇마다 CSP가 달라서 저장해 두면 안 됨 (#23 Nginx 조건과 같음)
            .cacheControl(CacheControl.noStore())
            .body(WidgetFramePage.html(publicId));
    }
}
