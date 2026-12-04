package com.ragdesk.platform.support.repository;

import com.ragdesk.platform.support.entity.SupportMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;
import java.util.List;

public interface SupportRoomMessageRepository extends JpaRepository<SupportMessage, Long> {

    @Query("""
        SELECT m FROM SupportMessage m
        WHERE m.room.id = :roomId AND m.seq > :afterSeq
        ORDER BY m.seq ASC
        """)
    List<SupportMessage> findMessagesAfter(
        @Param("roomId") Long roomId, @Param("afterSeq") Long afterSeq, Pageable pageable);
}
