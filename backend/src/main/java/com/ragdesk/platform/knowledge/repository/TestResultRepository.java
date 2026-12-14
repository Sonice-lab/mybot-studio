package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.TestResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TestResultRepository extends JpaRepository<TestResult, Long> {
    List<TestResult> findByTestRunIdOrderByIdAsc(Long testRunId);
}
