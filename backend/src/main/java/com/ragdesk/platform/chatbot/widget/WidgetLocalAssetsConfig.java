package com.ragdesk.platform.chatbot.widget;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

// 로컬 전용: 위젯 화면 정적 파일(/widget-assets/**)을 Spring이 프론트 빌드 결과물에서 내보냄
// 운영은 Nginx가 정적 파일로 처리하므로 이 설정이 없음 (iframe HTML과 같은 주소 → CSP 'self' 그대로 통과)
// 위치 기본값: bootRun 실행 위치(backend/) 기준 ../frontend/dist/widget-assets/
@Configuration
@Profile("local")
class WidgetLocalAssetsConfig implements WebMvcConfigurer {

    private final String assetsDir;

    WidgetLocalAssetsConfig(@Value("${app.widget.local-assets-dir:../frontend/dist/widget-assets/}") String assetsDir) {
        this.assetsDir = assetsDir;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Path.of(assetsDir).toAbsolutePath().normalize().toUri().toString();
        if (!location.endsWith("/")) {
            location += "/"; // 폴더가 아직 없으면 끝 /가 빠짐 → Spring은 폴더 위치를 /로 끝내야 함
        }
        registry.addResourceHandler("/widget-assets/**")
            .addResourceLocations(location)
            .setCacheControl(CacheControl.noCache()); // 다시 빌드하면 바로 반영
    }
}
