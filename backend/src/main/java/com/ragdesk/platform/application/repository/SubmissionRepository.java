package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.Submission;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    boolean existsByIdAndJobId(Long id, Long jobId);

    @Query("select s.objectKey from Submission s where s.id = :submissionId")
    Optional<String> findObjectKeyById(@Param("submissionId") Long submissionId);

    @Query("select max(s.version) from Submission s where s.jobId = :jobId")
    Optional<Integer> findLatestVersionByJobId(@Param("jobId") Long jobId);

    List<Submission> findByJobIdOrderByCreatedAtDescIdDesc(
        Long jobId,
        Pageable pageable
    );

    @Query("""
        select s from Submission s
        where s.jobId = :jobId
          and (
              s.createdAt < :createdAt
              or (s.createdAt = :createdAt and s.id < :submissionId)
          )
        order by s.createdAt desc, s.id desc
        """)
    List<Submission> findPageBefore(
        @Param("jobId") Long jobId,
        @Param("createdAt") Instant createdAt,
        @Param("submissionId") Long submissionId,
        Pageable pageable
    );
}
