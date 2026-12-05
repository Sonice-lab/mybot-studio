package com.ragdesk.platform.support.repository;

import com.ragdesk.platform.support.entity.SupportRoom;
import com.ragdesk.platform.support.entity.SupportRoomStatus;
import com.ragdesk.platform.support.entity.SupportRoomType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface SupportRoomRepository extends JpaRepository<SupportRoom, Long> {

    @Query("""
    select room
    from SupportRoom room
    where (:workspaceId is null or room.workspaceId = :workspaceId)
      and (:type is null or room.type = :type)
      and (:status is null or room.status = :status)
      and (
          :cursorId is null
          or room.lastActivityAt < :cursorTime
          or (room.lastActivityAt = :cursorTime and room.id < :cursorId)
      )
    order by room.lastActivityAt desc, room.id desc
    """)
    List<SupportRoom> findRoomPage(
        @Param("workspaceId") Long workspaceId,
        @Param("type") SupportRoomType type,
        @Param("status") SupportRoomStatus status,
        @Param("cursorTime") Instant cursorTime,
        @Param("cursorId") Long cursorId,
        Pageable pageable
    );

}
