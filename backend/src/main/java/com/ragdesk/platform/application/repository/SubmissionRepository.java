package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.Submission;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SubmissionRepository extends JpaRepository<Submission, Long> {

    @Query("select s.objectKey from Submission s where s.id = :submissionId")
    Optional<String> findObjectKeyById(@Param("submissionId") Long submissionId);

    @Query("select max(s.version) from Submission s where s.jobId = :jobId")
    Optional<Integer> findLatestVersionByJobId(@Param("jobId") Long jobId);
}
