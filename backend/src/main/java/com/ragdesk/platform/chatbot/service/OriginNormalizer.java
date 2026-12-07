package com.ragdesk.platform.chatbot.service;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

@Component
public class OriginNormalizer {

    public String normalize(String input) {
        //쪼개기 - 주소 형식이 아니면 거절
        URI uri;
        try {
            uri = new URI(input.trim());
        } catch (URISyntaxException e) {
            throw invalid();
        }
        String scheme = uri.getScheme() == null ? null :
            uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();

        // 2. 검사 — 하나라도 걸리면 거절
        if (input.contains("*")) throw invalid();
        // 와일드카드
        if (!"http".equals(scheme) && !"https".equals(scheme)) throw
            invalid();   // http·https만
        if (host == null) throw invalid();
        // "shop.com"처럼 scheme 없음
        if (uri.getUserInfo() != null) throw invalid();
        // "https://user@shop.com"
        String path = uri.getPath();
        if (path != null && !path.isEmpty() && !path.equals("/")) throw
            invalid(); // "/path"
        if (uri.getQuery() != null || uri.getFragment() != null) throw
            invalid(); // "?a=1", "#top"

        // 3. 다시 붙이기 — 포트가 없으면 기본 포트
        int port = uri.getPort();
        if (port == -1) {
            port = scheme.equals("https") ? 443 : 80;
        }
        return scheme + "://" + host.toLowerCase(Locale.ROOT) + ":" + port;

    }

    private BusinessException invalid() {
        return new BusinessException(ChatbotErrorCode.INVALID_ORIGIN);
    }
}
