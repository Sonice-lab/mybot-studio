package com.ragdesk.platform.support.repository;

import com.ragdesk.platform.support.entity.SupportMessage;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Optional;

public interface SupportRoomMessageRepository extends JpaRepository<SupportMessage, Long> {

    @Query("""
        SELECT m FROM SupportMessage m
        WHERE m.room.id = :roomId AND m.seq > :afterSeq
        ORDER BY m.seq ASC
        """)
    List<SupportMessage> findMessagesAfter(
        @Param("roomId") Long roomId, @Param("afterSeq") Long afterSeq, Pageable pageable);

    @Query("""
    select message
    from SupportMessage message
    join fetch message.sender
    where message.room.id in :roomIds
      and message.seq = (
          select max(candidate.seq)
          from SupportMessage candidate
          where candidate.room.id = message.room.id
      )
    """)
    List<SupportMessage> findLastMessages(@Param("roomIds") List<Long> roomIds);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
    select message
    from SupportMessage message
    where message.room.id = :roomId
      and message.sender.id = :senderId
      and message.clientMessageId = :clientMessageId
    """)
    Optional<SupportMessage> findExistingMessage(
        @Param("roomId") Long roomId,
        @Param("senderId") Long senderId,
        @Param("clientMessageId") String clientMessageId
    );
}
