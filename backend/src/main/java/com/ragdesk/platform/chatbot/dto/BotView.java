package com.ragdesk.platform.chatbot.dto;

import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.entity.BotSetting;

import java.util.Objects;

public record BotView(
    String id,
    String botName,          // 설정(BotSetting)에서
    String siteName,         // 설정(BotSetting)에서
    BotLifecycle lifecycle,
    boolean manualActive,    // bot.isManualEnabled()
    boolean refundBlocked,   // bot.isRefundBlock()
    boolean serviceAvailable,// bot.isServiceAvailable()
    String activeVersionId,
    String welcome,          // 설정(BotSetting)에서, 표시 설정 화면(C15)이 현재 값을 채우는 데 사용 (#83)
    String color,            // 설정(BotSetting)에서
    String contactText,      // 설정(BotSetting)에서
    String contactUrl        // 설정(BotSetting)에서
) {
    public static BotView from(Bot bot, BotSetting setting) {
        return new BotView(
            String.valueOf(bot.getId()),
            setting != null ? setting.getBotName() : null,
            setting != null ? setting.getSiteName() : null,
            bot.getLifecycle(),
            bot.isManualEnabled(),
            bot.isRefundBlock(),
            bot.isServiceAvailable(),
            Objects.toString(bot.getActiveVersionId(), null),
            setting != null ? setting.getWelcome() : null,
            setting != null ? setting.getColor() : null,
            setting != null ? setting.getContactText() : null,
            setting != null ? setting.getContactUrl() : null
        );
    }
}
