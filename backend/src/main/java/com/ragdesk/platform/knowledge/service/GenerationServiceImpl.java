package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.dto.GenerationRunView;
import com.ragdesk.platform.knowledge.entity.GenerationRun;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.repository.GenerationRunRepository;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;


@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GenerationServiceImpl implements GenerationService {


    // shortcut: #12 AI 업체 선정 전 임시값, 선정 후 EmbeddingClient에서 받도록 변경
    private static final String EMBEDDING_MODEL = "pending";
    private static final int DIMENSION = 16;
    static final int PAGE_SIZE = 30; // 05-01은 limit 요청 값 없음 → 고정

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

    // 없는 작업이어도 빈 목록 (작업 존재 확인 계약이 application 모듈에 없음. 운영자 전용이라 숨길 정보도 없음)
    @Override
    public CursorPage<GenerationRunView> getRuns(Long jobId, String cursor) {
        Long cursorId = cursor == null ? null : decode(cursor);

        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<GenerationRun> rows = generationRunRepository.findPage(jobId, cursorId, Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<GenerationRun> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));

        String nextCursor = hasMore ? encode(page.getLast().getId()) : null;
        return new CursorPage<>(page.stream().map(GenerationRunView::from).toList(), nextCursor);
    }

    // cursor: 마지막 항목 id를 Base64url로 감싼 불투명 문자열 (TokenWalletQueryService와 같은 형식)
    private static String encode(long id) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Long.toString(id).getBytes(StandardCharsets.UTF_8));
    }

    private static long decode(String cursor) {
        try {
            long id = Long.parseLong(new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8));
            if (id < 1) {
                throw new IllegalArgumentException("invalid generation run cursor");
            }
            return id;
        } catch (IllegalArgumentException e) { // NumberFormatException도 여기 포함
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    // 후보 버전에 지금 청킹 설정을 고정 기록 → 나중에 설정이 바뀌어도 이 버전이 어떻게 잘렸는지 남음
    private String chunkConfigJson() {
        return "{\"size\":%d,\"overlap\":%d}".formatted(chunkProperties.size(), chunkProperties.overlap());
    }
}
