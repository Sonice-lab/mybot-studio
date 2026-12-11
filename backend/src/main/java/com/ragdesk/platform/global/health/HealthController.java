package com.ragdesk.platform.global.health;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 반환값을 화면이 아니라 JSON으로 응답하는 컨트롤러
@RestController
public class HealthController {

    // GET /api/health 요청을 처리 (SecurityConfig에서 로그인 없이 허용)
    @GetMapping("/api/health")
    public Map<String, String> health() {
        // {"status":"ok"} 로 변환되어 응답
        return Map.of("status", "ok");
    }

}
