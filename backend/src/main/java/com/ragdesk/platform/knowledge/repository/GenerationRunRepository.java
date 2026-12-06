package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.GenerationRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface GenerationRunRepository extends JpaRepository<GenerationRun, Long> {

    Optional<GenerationRun> findByJobIdAndRunningSlot(@Param("jobId") Long jobId,
                                                      @Param("runningSlot") Integer runningSlot);

    @Query("""
            select coalesce(max(g.attempt),0) from GenerationRun g
            where g.jobId = :jobId
        """)
    int findMaxAttempt(@Param("jobId") Long jobId);
}
