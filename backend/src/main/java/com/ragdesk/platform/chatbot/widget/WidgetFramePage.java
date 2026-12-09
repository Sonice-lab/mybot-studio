package com.ragdesk.platform.chatbot.widget;

import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// iframe HTML과 봇별 CSP를 만듦 (API-06-12, #30)
// HTML 모양은 #50(이용희 님)과 합의: /widget-assets/ 고정 파일 + data-public-id 하나
final class WidgetFramePage {

    static final String ASSET_JS = "/widget-assets/widget-frame.js";
    static final String ASSET_CSS = "/widget-assets/widget-frame.css";

    // 봇마다 같은 부분. HTML 안에 직접 쓴 스크립트가 없어서 'self'만 허용
    private static final String BASE_POLICY = "default-src 'none'; script-src 'self'; style-src 'self'; "
        + "img-src 'self' data:; font-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; ";

    // OriginNormalizer 저장 형식: scheme://host:port (CSP 헤더에 끼워 넣기 방지용 재검사)
    private static final Pattern NORMALIZED_ORIGIN = Pattern.compile("^(https?)://([a-z0-9.-]+):(\\d{1,5})$");

    private WidgetFramePage() {
    }

    static String html(String publicId) {
        return """
            <!DOCTYPE html>
            <html lang="ko">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>챗봇</title>
            <link rel="stylesheet" href="%s">
            </head>
            <body>
            <div id="root" data-public-id="%s"></div>
            <script type="module" src="%s"></script>
            </body>
            </html>
            """.formatted(ASSET_CSS, HtmlUtils.htmlEscape(publicId), ASSET_JS);
    }

    // 없는 공개 ID (설치 코드 오타 등). 방문자에게는 한 줄 안내만
    static String notFoundHtml() {
        return """
            <!DOCTYPE html>
            <html lang="ko">
            <head><meta charset="utf-8"><title>챗봇</title></head>
            <body><p>챗봇을 찾을 수 없습니다.</p></body>
            </html>
            """;
    }

    // 허용 도메인이 없으면 'none' → 어느 사이트에도 뜨지 않음
    static String contentSecurityPolicy(List<String> allowedOrigins) {
        String ancestors = allowedOrigins.stream()
            .map(WidgetFramePage::toCspSource)
            .filter(Objects::nonNull)
            .distinct()
            .collect(Collectors.joining(" "));
        return BASE_POLICY + "frame-ancestors " + (ancestors.isEmpty() ? "'none'" : ancestors);
    }

    // 기본 포트(https 443, http 80)는 빼서 넣음. 형식이 다르면 버림
    static String toCspSource(String origin) {
        if (origin == null) {
            return null;
        }
        Matcher m = NORMALIZED_ORIGIN.matcher(origin);
        if (!m.matches()) {
            return null;
        }
        String scheme = m.group(1);
        String port = m.group(3);
        boolean defaultPort = ("https".equals(scheme) && "443".equals(port)) || ("http".equals(scheme) && "80".equals(port));
        return scheme + "://" + m.group(2) + (defaultPort ? "" : ":" + port);
    }
}
