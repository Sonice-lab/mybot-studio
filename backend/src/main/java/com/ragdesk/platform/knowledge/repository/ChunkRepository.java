package com.ragdesk.platform.knowledge.repository;

import com.ragdesk.platform.knowledge.entity.Chunk;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChunkRepository extends JpaRepository<Chunk, Long> {
}
