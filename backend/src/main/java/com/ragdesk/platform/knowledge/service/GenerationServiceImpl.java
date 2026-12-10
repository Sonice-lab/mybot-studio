package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;


@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GenerationServiceImpl implements GenerationService {


    // shortcut: #12 AI 업체 선정 전 임시값, 선정 후 EmbeddingClient에서 받도록 변경
    private static final String EMBEDDING_MODEL = "pending";
    private static final int DIMENSION = 16;

    private final GenerationRunRepository generationRunRepository;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final ChunkProperties chunkProperties;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    //트랜잭션 안에서만 불러라
    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public Long enqueueGeneration(Long jobId, Long botId, Long submissionId) {
        //이미 주문이 있나?
        Optional<GenerationRun> existing =
            generationRunRepository.findByJobIdAndRunningSlot(jobId, 1);
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        Instant now = clock.instant();

        int version = knowledgeVersionRepository.findMaxVersion(botId) + 1;
        KnowledgeVersion saveVersion = knowledgeVersionRepository.save(
            KnowledgeVersion.builder()
                .botId(botId)
                .submissionId(submissionId)
                .version(version)
                .embeddingModel(EMBEDDING_MODEL)
                .dimension(DIMENSION)
                .chunkConfig(chunkConfigJson())
                .now(now)
                .build()
        );

        int attempt = generationRunRepository.findMaxAttempt(jobId) + 1;

        GenerationRun saveGeneration = generationRunRepository.save(
            GenerationRun.builder()
                .attempt(attempt)
                .jobId(jobId)
                .knowledgeVersionId(saveVersion.getId())
                .now(now)
                .build()
        );

        // 커밋 뒤에 GenerationDispatcher가 받아 실행. 롤백되면 신호도 사라짐
        eventPublisher.publishEvent(new GenerationQueued(saveGeneration.getId()));
        return saveGeneration.getId();
    }

    // 후보 버전에 지금 청킹 설정을 고정 기록 → 나중에 설정이 바뀌어도 이 버전이 어떻게 잘렸는지 남음
    private String chunkConfigJson() {
        return "{\"size\":%d,\"overlap\":%d}".formatted(chunkProperties.size(), chunkProperties.overlap());
    }
}
