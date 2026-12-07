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
    String activeVersionId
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
            Objects.toString(bot.getActiveVersionId(), null)
        );
    }
}
