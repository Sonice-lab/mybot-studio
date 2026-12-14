package com.ragdesk.platform.application.repository;

import com.ragdesk.platform.application.entity.Quote;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface QuoteRepository extends JpaRepository<Quote, Long> {

    boolean existsByJobId(Long jobId);

    List<Quote> findByJobIdOrderByCreatedAtDescIdDesc(Long jobId);
}
