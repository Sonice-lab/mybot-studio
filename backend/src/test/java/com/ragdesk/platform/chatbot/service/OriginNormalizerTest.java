package com.ragdesk.platform.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

// 허용 도메인 정규화 규칙 (#48, F-BOT-003). DB 없이 글자만 확인
class OriginNormalizerTest {

    private final OriginNormalizer normalizer = new OriginNormalizer();

    @ParameterizedTest
    @CsvSource({
            "https://shop.com,          https://shop.com:443",
            "https://shop.com:443,      https://shop.com:443",
            "HTTPS://SHOP.COM,          https://shop.com:443",
            "https://shop.com/,         https://shop.com:443",
            "'  https://shop.com  ',    https://shop.com:443",
            "http://shop.com,           http://shop.com:80",
            "http://localhost:3000,     http://localhost:3000",
            "https://sub.shop.co.kr,    https://sub.shop.co.kr:443"
    })
    void 같은_사이트는_한_가지_모양으로_통일된다(String input, String expected) {
        assertThat(normalizer.normalize(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "*.shop.com",               // 와일드카드
            "https://*.shop.com",       // 와일드카드
            "https://shop.com/path",    // 경로
            "https://shop.com?a=1",     // 쿼리
            "https://shop.com#top",     // fragment
            "https://user@shop.com",    // 사용자 정보
            "ftp://shop.com",           // http·https 아님
            "shop.com",                 // scheme 없음
            "https://",                 // host 없음
            "https://shop com"          // 주소 형식 아님
    })
    void 잘못된_주소는_INVALID_ORIGIN(String input) {
        assertThatThrownBy(() -> normalizer.normalize(input))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ChatbotErrorCode.INVALID_ORIGIN);
    }
}
