package com.ragdesk.platform.notification.repository;

import com.ragdesk.platform.notification.entity.Notification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    // recordOnce 저장. UK(member_id, event_key) 중복일 때만 아무것도 하지 않음
    // INSERT IGNORE를 쓰지 않는 이유: IGNORE는 없는 회원(FK 위반)·500자 초과 summary까지 경고로 바꿔 성공 처리함
    // ON DUPLICATE KEY UPDATE id = id는 중복만 무시하고 나머지 오류는 그대로 던짐
    @Modifying
    @Query(value = """
            INSERT INTO notifications
                (created_at, updated_at, member_id, event_key, type, target_type, target_id, summary)
            VALUES
                (:now, :now, :memberId, :eventKey, :type, :targetType, :targetId, :summary)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    void insertOnce(@Param("now") Instant now,
                    @Param("memberId") Long memberId,
                    @Param("eventKey") String eventKey,
                    @Param("type") String type,
                    @Param("targetType") String targetType,
                    @Param("targetId") Long targetId,
                    @Param("summary") String summary);

    // API-09-01 본인 알림 목록. 정렬 createdAt, id 내림차순 (api.md 2장)
    // cursorId가 null이면 첫 페이지
    @Query("""
            SELECT n FROM Notification n
            WHERE n.memberId = :memberId
              AND (
                  :cursorId IS NULL
                  OR n.createdAt < :cursorTime
                  OR (n.createdAt = :cursorTime AND n.id < :cursorId)
              )
            ORDER BY n.createdAt DESC, n.id DESC
            """)
    List<Notification> findPage(@Param("memberId") Long memberId,
                                @Param("cursorTime") Instant cursorTime,
                                @Param("cursorId") Long cursorId,
                                Pageable pageable);

    // API-09-01·09-02 미확인 개수
    long countByMemberIdAndReadAtIsNull(Long memberId);

    // API-09-03 확인 처리. 본인 것 + 아직 미확인인 것만 바꿈
    // - 다른 회원의 ID는 조건에서 걸러져 조용히 무시
    // - 이미 확인한 알림은 read_at IS NULL에서 걸러져 처음 확인 시각이 유지됨 (두 번 불러도 안전)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Notification n
            SET n.readAt = :now, n.updatedAt = :now
            WHERE n.memberId = :memberId
              AND n.id IN :ids
              AND n.readAt IS NULL
            """)
    int markRead(@Param("memberId") Long memberId,
                 @Param("ids") Collection<Long> ids,
                 @Param("now") Instant now);
}
