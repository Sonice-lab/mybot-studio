package com.ragdesk.platform.statistics.repository;

import com.ragdesk.platform.statistics.entity.QuestionOutcome;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuestionOutcomeRepository extends JpaRepository<QuestionOutcome, Long> {

    boolean existsByBotIdAndRequestKey(Long botId, String requestKey);
}
