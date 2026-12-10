package com.ragdesk.platform.chatbot.widget;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class WidgetFramePageTest {

    @Test
    void defaultPortIsRemovedAndOtherPortKept() {
        assertThat(WidgetFramePage.toCspSource("https://shop.example:443")).isEqualTo("https://shop.example");
        assertThat(WidgetFramePage.toCspSource("http://shop.example:80")).isEqualTo("http://shop.example");
        assertThat(WidgetFramePage.toCspSource("http://localhost:3000")).isEqualTo("http://localhost:3000");
    }

    @Test
    void valuesThatCouldBreakHeaderAreDropped() {
        String csp = WidgetFramePage.contentSecurityPolicy(List.of(
            "https://shop.example:443",
            "https://evil.example:443; script-src *",
            "https://*.example:443",
            "javascript:alert(1)"));

        assertThat(csp).endsWith("frame-ancestors https://shop.example");
        assertThat(csp).doesNotContain("evil").doesNotContain("*");
    }

    @Test
    void noAllowedOriginMeansNone() {
        assertThat(WidgetFramePage.contentSecurityPolicy(List.of())).endsWith("frame-ancestors 'none'");
    }

    @Test
    void publicIdIsEscapedInHtml() {
        String html = WidgetFramePage.html("a\"><script>x</script>");

        assertThat(html).contains("data-public-id=\"a&quot;&gt;&lt;script&gt;x&lt;/script&gt;\"");
        assertThat(html).doesNotContain("<script>x");
    }
}
