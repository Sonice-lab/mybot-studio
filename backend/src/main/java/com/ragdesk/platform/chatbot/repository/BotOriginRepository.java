package com.ragdesk.platform.chatbot.repository;

import com.ragdesk.platform.chatbot.entity.BotOrigin;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BotOriginRepository extends JpaRepository<BotOrigin, Long> {

    List<BotOrigin> findByBotId(Long botId);

    boolean existsByBotIdAndOrigin(Long botId, String origin);
}
