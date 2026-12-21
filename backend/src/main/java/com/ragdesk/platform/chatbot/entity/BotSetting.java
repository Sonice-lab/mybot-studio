package com.ragdesk.platform.chatbot.entity;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.util.StringUtils;

import java.time.Instant;

@Table(name = "bot_settings")
@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotSetting {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long botId;

    @Column(nullable = false, length = 100)
    private String botName;

    @Column(nullable = false, length = 200)
    private String siteName;

    //공식 문의처 텍스트
    @Column(length = 500)
    private String contactText;

    //공식 문의처 HTTP/HTTPS 절대 URL
    @Column(length = 2048)
    private String contactUrl;

    @Column(nullable = false, columnDefinition = "text")
    private String welcome;

    @Column(nullable = false, length = 16)
    private String color;

    //개정
    @Column(nullable = false)
    private int revision;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "json")
    private String retrievalConfig;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public BotSetting(Long botId, String botName, String siteName, String contactText, String contactUrl, String welcome, String color, int revision, String retrievalConfig, Instant now) {
        if (!StringUtils.hasText(contactText) && !StringUtils.hasText(contactUrl)) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        this.botId = botId;
        this.botName = botName;
        this.siteName = siteName;
        this.contactText = contactText;
        this.contactUrl = contactUrl;
        this.welcome = welcome;
        this.color = color;
        this.revision = revision;
        this.retrievalConfig = retrievalConfig;
        this.createdAt = now;
    }

    // 표시 설정 수정 (#83): 설정은 불변이라 고치지 않고, 같은 챗봇의 다음 revision을 새로 만든다.
    // 검색 설정(retrievalConfig)은 그대로 이어받음
    public BotSetting nextRevision(String botName, String siteName, String contactText, String contactUrl,
                                   String welcome, String color, int revision, Instant now) {
        return new BotSetting(this.botId, botName, siteName, contactText, contactUrl,
            welcome, color, revision, this.retrievalConfig, now);
    }
}
