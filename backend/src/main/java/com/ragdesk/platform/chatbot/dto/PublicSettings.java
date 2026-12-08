package com.ragdesk.platform.chatbot.dto;

import com.ragdesk.platform.chatbot.entity.BotSetting;

public record PublicSettings(String botName, String siteName, String welcome,
                             String color, String contactText, String contactUrl) {
    public static PublicSettings from(BotSetting setting) {
        return new PublicSettings(
            setting.getBotName(),
            setting.getSiteName(),
            setting.getWelcome(),
            setting.getColor(),
            setting.getContactText(),
            setting.getContactUrl()
        );
    }
}
