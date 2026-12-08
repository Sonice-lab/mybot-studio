package com.ragdesk.platform.chatbot.dto;

import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotOrigin;
import com.ragdesk.platform.chatbot.entity.BotSetting;

import java.util.List;

public record WidgetBotView(Long botId, boolean serviceAvailable,
                            List<String> allowedOrigins, PublicSettings publicSettings) {
    public static WidgetBotView from(Bot bot, List<BotOrigin> origins, BotSetting botSetting) {
        List<String> allowedOriginList = origins.stream().map(BotOrigin::getOrigin).toList();
        PublicSettings settings = botSetting == null ? null : PublicSettings.from(botSetting);
        return new WidgetBotView(
            bot.getId(),
            bot.isServiceAvailable(),
            allowedOriginList,
            settings
        );
    }
}
