package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.service.SubmissionSourceService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.knowledge.chunk.ChunkDraft;
import com.ragdesk.platform.knowledge.chunk.ChunkProperties;
import com.ragdesk.platform.knowledge.chunk.Chunker;
import com.ragdesk.platform.knowledge.pdf.PageText;
import com.ragdesk.platform.knowledge.pdf.PdfExtractionException;
import com.ragdesk.platform.knowledge.pdf.PdfTextExtractor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Supplier;

// 생성 실행 1건을 처음부터 끝까지 진행 (#42)
// 트랜잭션 없음: PDF 읽기·임베딩 같은 긴 작업을 DB 잠금 없이 하고, 상태 변경만 GenerationTx의 짧은 트랜잭션으로
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationWorker {

    static final String EXTRACTOR_NOT_READY = "PDF_EXTRACTOR_NOT_READY";
    static final String NO_TEXT = "NO_EXTRACTABLE_TEXT";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    static final String JOB_NOT_GENERATABLE = "JOB_NOT_GENERATABLE";
    static final String SOURCE_NOT_FOUND = "SOURCE_NOT_FOUND";

    private final GenerationTx generationTx;
    private final Chunker chunker;
    // shortcut: 지금 설정으로 자름. 등록 후 실행 전에 설정을 바꿔 재배포하면 버전에 기록된 값과 달라짐 → 그때 chunk_config를 읽어 쓰기
    private final ChunkProperties chunkProperties;
    // shortcut: #35 구현 빈이 아직 없어 기동이 깨지지 않게 선택 주입(없으면 EXTRACTOR_NOT_READY). #35 머지 후 PdfTextExtractor 직접 주입으로
    private final ObjectProvider<PdfTextExtractor> pdfTextExtractor;
    private final SubmissionSourceService submissionSourceService;
    private final ChunkEmbeddingService chunkEmbeddingService;

    public void run(Long runId) {
        process(runId, () -> extractPages(runId));
    }

    // pages: PDF 페이지별 글. 테스트에서는 가짜 페이지를 넣음
    void process(Long runId, Supplier<List<PageText>> pages) {
        boolean claimed;
        try {
            claimed = generationTx.claim(runId);
        } catch (BusinessException e) {
            rejectQuietly(runId, e); // 작업이 생성할 수 없는 상태(환불 중 등)
            return;
        }
        if (!claimed) {
            return; // 다른 곳이 이미 실행 중이거나 끝난 실행
        }
        try {
            List<PageText> extracted = pages.get();
            List<ChunkDraft> chunks = chunker.split(extracted, chunkProperties);
            if (chunks.isEmpty()) {
                throw new GenerationFailure(NO_TEXT);
            }
            // 임베딩은 외부 호출이라 트랜잭션 밖에서, 저장은 다 검사한 뒤 한 번에 (ChunkEmbeddingService)
            chunkEmbeddingService.embedAndSave(generationTx.candidateVersion(runId).getId(), chunks);
            generationTx.finish(runId, (int) extracted.stream().filter(PageText::failed).count());
        } catch (RuntimeException e) {
            failQuietly(runId, e);
        }
    }

    // 문서 단위 추출 실패는 #35 사유 이름을 그대로 실패 코드로 기록 (INVALID_PDF·TIMEOUT·STORAGE_READ_FAILED)
    private List<PageText> extractPages(Long runId) {
        PdfTextExtractor extractor = pdfTextExtractor.getIfAvailable();
        if (extractor == null) {
            throw new GenerationFailure(EXTRACTOR_NOT_READY);
        }
        String objectKey;
        try {
            objectKey = submissionSourceService.findObjectKey(generationTx.candidateVersion(runId).getSubmissionId());
        } catch (BusinessException e) {
            throw new GenerationFailure(SOURCE_NOT_FOUND); // 원본 제출본이 없음 (RESOURCE_NOT_FOUND)
        }
        try {
            return extractor.extract(objectKey);
        } catch (PdfExtractionException e) {
            throw new GenerationFailure(e.reason().name());
        }
    }

    private void rejectQuietly(Long runId, BusinessException cause) {
        log.warn("생성 실행 {} 시작 거절 (작업 상태 확인 실패): {}", runId, cause.errorCode());
        try {
            generationTx.reject(runId, JOB_NOT_GENERATABLE);
        } catch (RuntimeException e) {
            log.warn("생성 실행 {} 거절 기록 못 함 (그 사이 다른 곳이 시작했을 수 있음): {}", runId, e.getMessage());
        }
    }

    // 실패 기록까지 실패하면(재기동 복구가 먼저 FAILED로 바꾼 경우 등) 로그만 남김
    private void failQuietly(Long runId, RuntimeException cause) {
        String code;
        if (cause instanceof GenerationFailure failure) {
            code = failure.code();
        } else {
            code = INTERNAL_ERROR;
            log.error("생성 실행 {} 중 예상하지 못한 오류", runId, cause);
        }
        try {
            generationTx.fail(runId, code);
        } catch (RuntimeException e) {
            log.warn("생성 실행 {} 실패 기록 못 함 (이미 종료됐을 수 있음): {}", runId, e.getMessage());
        }
    }
}
