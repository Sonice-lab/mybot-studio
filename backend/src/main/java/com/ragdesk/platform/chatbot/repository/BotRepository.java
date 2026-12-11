package com.ragdesk.platform.chatbot.repository;

import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BotRepository extends JpaRepository<Bot, Long> {

    @Query("""
    select b from Bot b
    where b.workspaceId = :workspaceId
    and b.lifecycle = :lifecycle
    order by b.id desc
""")
    List<Bot> findMyBotsByLifecycle(@Param("workspaceId") Long workspaceId, @Param("lifecycle") BotLifecycle lifecycle);

    Optional<Bot> findByIdAndWorkspaceId(Long id, Long workspaceId);

    // SELECT ... FOR UPDATE: 다른 트랜잭션은 이 트랜잭션이 끝날 때까지 대기
    // 반드시 @Transactional 안에서 호출
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bot b where b.id = :id")
    Optional<Bot> findByIdForUpdate(@Param("id") Long id);

    Optional<Bot> findByPublicId(String publicId);
}
