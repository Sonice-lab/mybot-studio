package com.ragdesk.platform.chatbot.entity;

import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Table(name = "bots")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Bot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    //고객사 계정 한 묶음
    @Column(nullable = false)
    private Long workspaceId;
    @Column(nullable = false, length = 64)
    private String publicId;
    //active 버전 식별자
    private Long activeVersionId;
    //active 설정 식별자
    private Long activeSettingId;
    //챗봇 생명주기
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private BotLifecycle lifecycle;

    @Column(nullable = false)
    private boolean manualEnabled;
    @Column(nullable = false)
    private boolean refundBlock;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public static Bot createCandidate(Long workspaceId, String publicId, Instant now) {
        Bot bot = new Bot();
        bot.workspaceId = workspaceId;
        bot.publicId = publicId;
        bot.lifecycle = BotLifecycle.PROVISIONING;
        bot.createdAt = now;
        return bot;
    }

    //승인 완료시 변경 메서드
    public void activate(Long versionId, Long settingId) {
        if (this.lifecycle != BotLifecycle.PROVISIONING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.activeVersionId = versionId;
        this.activeSettingId = settingId;
        this.lifecycle = BotLifecycle.ISSUED;
        this.manualEnabled = true;
    }

    //표시 설정 수정 (#83): 새 설정 revision을 활성 설정으로 교체. 운영 중인 챗봇만
    public void changeActiveSetting(Long settingId) {
        if (this.lifecycle != BotLifecycle.ISSUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.activeSettingId = settingId;
    }

    //챗봇 끄고 키는 상태값 변경 메서드
    public void changeManualEnabled(boolean on) {
        if (this.lifecycle != BotLifecycle.ISSUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        if (on && this.refundBlock) {
            throw new BusinessException(ChatbotErrorCode.REFUND_BLOCKED);
        }
        this.manualEnabled = on;
    }

    // 환불 접수시 true, 반려, 철회시 false
    public void changeRefundBlock(boolean on) {
        if (this.lifecycle == BotLifecycle.REVOKED || this.lifecycle == BotLifecycle.WITHDRAWN) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.refundBlock = on;
    }

    //최초 환불 완료 (#31) · 제작 불가 환불 완료 (#69, 승인 전 챗봇)
    public void revoke() {
        if (this.lifecycle != BotLifecycle.ISSUED && this.lifecycle != BotLifecycle.PROVISIONING) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.lifecycle = BotLifecycle.REVOKED;
    }

    //회원 탈퇴 완료 (#70). 승인 전·운영 중 챗봇만 종료. 이미 끝난 챗봇은 호출자가 걸러서 부름
    public void withdraw() {
        if (this.lifecycle != BotLifecycle.PROVISIONING && this.lifecycle != BotLifecycle.ISSUED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        this.lifecycle = BotLifecycle.WITHDRAWN;
    }

    public boolean isServiceAvailable() {
        return this.lifecycle == BotLifecycle.ISSUED && manualEnabled && !refundBlock;
    }


}
