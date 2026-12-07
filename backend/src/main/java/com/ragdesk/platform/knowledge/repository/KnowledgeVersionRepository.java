package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface KnowledgeVersionRepository extends JpaRepository<KnowledgeVersion, Long> {

    @Query("""
            select coalesce(max(k.version),0) from KnowledgeVersion k
            where k.botId = :botId
        """)
    int findMaxVersion(@Param("botId") Long botId);
}
