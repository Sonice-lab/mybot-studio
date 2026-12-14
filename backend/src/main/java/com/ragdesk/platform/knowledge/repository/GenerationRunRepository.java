package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.GenerationRunStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface GenerationRunRepository extends JpaRepository<GenerationRun, Long> {

    Optional<GenerationRun> findByJobIdAndRunningSlot(@Param("jobId") Long jobId,
                                                      @Param("runningSlot") Integer runningSlot);

    @Query("""
            select coalesce(max(g.attempt),0) from GenerationRun g
            where g.jobId = :jobId
        """)
    int findMaxAttempt(@Param("jobId") Long jobId);

    // QUEUED일 때만 RUNNING으로 바꿈. 동시에 여러 곳에서 불러도 DB가 한 곳만 1을 돌려줌
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update GenerationRun g
            set g.status = :running, g.startedAt = :now
            where g.id = :id and g.status = :queued
        """)
    int claim(@Param("id") Long id, @Param("now") Instant now,
              @Param("queued") GenerationRunStatus queued, @Param("running") GenerationRunStatus running);

    // 상태별 실행 번호를 오래된 순으로 (1분 재확인 스케줄러가 QUEUED를 찾을 때)
    @Query("select g.id from GenerationRun g where g.status = :status order by g.id")
    List<Long> findIdsByStatus(@Param("status") GenerationRunStatus status, Pageable pageable);

    // 이 시각 전에 시작한 실행 번호 (재기동 복구: 이번 서버가 켜지기 전에 시작한 RUNNING을 찾을 때)
    @Query("select g.id from GenerationRun g where g.status = :status and g.startedAt < :before order by g.id")
    List<Long> findIdsByStatusAndStartedBefore(@Param("status") GenerationRunStatus status,
                                               @Param("before") Instant before);

    // API-05-01 작업별 실행 목록. 최신순, cursorId보다 작은 id만 (null이면 첫 페이지)
    // 실행은 추가만 되고 id가 자동 증가 → id 순서 = 생성 순서
    @Query("""
            select g from GenerationRun g
            where g.jobId = :jobId and (:cursorId is null or g.id < :cursorId)
            order by g.id desc
        """)
    List<GenerationRun> findPage(@Param("jobId") Long jobId, @Param("cursorId") Long cursorId, Limit limit);

    // SELECT ... FOR UPDATE: 종료 처리 중 다른 트랜잭션(재기동 복구 등)이 같은 실행을 바꾸지 못하게
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from GenerationRun g where g.id = :id")
    Optional<GenerationRun> findByIdForUpdate(@Param("id") Long id);
}
