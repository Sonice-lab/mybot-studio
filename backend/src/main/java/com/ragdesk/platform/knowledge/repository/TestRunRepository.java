package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TestRunRepository extends JpaRepository<TestRun, Long> {

    boolean existsByJobIdAndRunningSlotIsNotNull(Long jobId);

    Optional<TestRun> findTopByJobIdOrderByIdDesc(Long jobId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TestRun t where t.id = :id")
    Optional<TestRun> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            select t from TestRun t
            where t.jobId = :jobId and (:cursorId is null or t.id < :cursorId)
            order by t.id desc
        """)
    List<TestRun> findPage(@Param("jobId") Long jobId, @Param("cursorId") Long cursorId, Limit limit);

    @Query("select t.id from TestRun t where t.status in :statuses order by t.id")
    List<Long> findIdsByStatusIn(@Param("statuses") List<TestRunStatus> statuses);


}
