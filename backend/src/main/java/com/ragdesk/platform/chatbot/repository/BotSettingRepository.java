package com.ragdesk.platform.chatbot.repository;

import com.ragdesk.platform.chatbot.entity.BotSetting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BotSettingRepository extends JpaRepository<BotSetting, Long> {
}
