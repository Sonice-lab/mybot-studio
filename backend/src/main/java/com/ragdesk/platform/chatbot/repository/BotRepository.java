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

    // 완성된 뒤 환불로 종료된 챗봇 (#359). 활성 설정이 없으면 완성된 적이 없는 것(제작 불가 환불)이라 뺌
    @Query("""
    select b from Bot b
    where b.workspaceId = :workspaceId
    and b.lifecycle = com.ragdesk.platform.chatbot.entity.BotLifecycle.REVOKED
    and b.activeSettingId is not null
    order by b.id desc
""")
    List<Bot> findMyEndedBots(@Param("workspaceId") Long workspaceId);

    Optional<Bot> findByIdAndWorkspaceId(Long id, Long workspaceId);

    // #39 결제 목록의 소유 범위를 제한하기 위한 ID 조회.
    // 종료된 챗봇의 결제 이력도 조회할 수 있도록 워크스페이스 조건만 적용한다.
    @Query("select b.id from Bot b where b.workspaceId = :workspaceId")
    List<Long> findIdsByWorkspaceId(@Param("workspaceId") Long workspaceId);

    // SELECT ... FOR UPDATE: 다른 트랜잭션은 이 트랜잭션이 끝날 때까지 대기
    // 반드시 @Transactional 안에서 호출
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Bot b where b.id = :id")
    Optional<Bot> findByIdForUpdate(@Param("id") Long id);

    Optional<Bot> findByPublicId(String publicId);

    // 챗봇 → 워크스페이스 (#69 자동 등록 환불 알림, #71). 값만 조회
    @Query("select b.workspaceId from Bot b where b.id = :id")
    Optional<Long> findWorkspaceIdById(@Param("id") Long id);
}
