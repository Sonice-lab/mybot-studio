package com.ragdesk.platform.chatbot.repository;

import com.ragdesk.platform.chatbot.entity.BotSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BotSettingRepository extends JpaRepository<BotSetting, Long> {

    // 새 설정 revision을 정할 때 (없으면 0). UNIQUE(bot_id, revision)이 중복을 막음
    @Query("select coalesce(max(s.revision), 0) from BotSetting s where s.botId = :botId")
    int findMaxRevision(@Param("botId") Long botId);
}
