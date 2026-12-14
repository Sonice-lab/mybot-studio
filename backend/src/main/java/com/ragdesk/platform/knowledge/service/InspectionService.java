package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView;
import com.ragdesk.platform.knowledge.dto.InspectionAnswerView.Source;
import com.ragdesk.platform.knowledge.entity.Chunk;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.repository.ChunkRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.knowledge.service.RagAnswerService.Citation;
import com.ragdesk.platform.knowledge.service.RagAnswerService.RagAnswer;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

// 검수 질문 (#46, API-05-07): 담당 운영자가 후보 지식·설정으로 실제 RAG 답변과 출처를 확인
// 고객 토큰·질문 통계는 건드리지 않음 (토큰 계약을 부르지 않음)
@Service
@RequiredArgsConstructor
public class InspectionService {

    private static final int EXCERPT_LENGTH = 200;

    private final ProductionJobRepository productionJobRepository;
    private final TestRunRepository testRunRepository;
    private final ChunkRepository chunkRepository;
    private final RoomAssignmentService roomAssignmentService;
    private final RagAnswerService ragAnswerService;
    private final TransactionTemplate transaction;

    public InspectionAnswerView ask(LoginUser loginUser, Long jobId, String question) {
        // 담당 확인은 짧은 트랜잭션에서 끝내고, 검색·AI 호출은 잠금 없이 밖에서 (RagAnswerService 계약)
        TestRun candidate = transaction.execute(status -> findCandidate(loginUser, jobId));
        RagAnswer rag = ragAnswerService.answer(candidate.getKnowledgeVersionId(), candidate.getSettingId(), question.strip());
        return new InspectionAnswerView(rag.outcome(), rag.answer(), rag.reason(),
            sources(candidate.getKnowledgeVersionId(), rag.citations()));
    }

    // 담당 확인(아무도 안 맡았으면 선점) → 작업이 INSPECTION인지 → 검수 대상 = 작업을 INSPECTION으로 보낸 최신 통과 테스트
    // 승인(#46 2단계)도 이 실행이 지금 후보와 같은지 다시 확인하므로, 검수한 것과 승인하는 것이 같음
    private TestRun findCandidate(LoginUser loginUser, Long jobId) {
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        roomAssignmentService.claimForAction(loginUser, roomId);
        ProductionJob job = productionJobRepository.findById(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        if (job.getStatus() != ProductionJobStatus.INSPECTION) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        return testRunRepository.findTopByJobIdOrderByIdDesc(jobId)
            .filter(run -> run.getStatus() == TestRunStatus.SUCCEEDED && Boolean.TRUE.equals(run.getPassed()))
            .orElseThrow(() -> new BusinessException(CommonErrorCode.INVALID_STATE));
    }

    // 인용 순서대로 청크 제목·본문 앞부분을 붙임. 버전 조건을 같이 걸어 다른 버전 청크는 안 나옴
    private List<Source> sources(Long versionId, List<Citation> citations) {
        if (citations.isEmpty()) {
            return List.of();
        }
        Map<Long, Chunk> chunks = chunkRepository
            .findByKnowledgeVersionIdAndIdIn(versionId, citations.stream().map(Citation::chunkId).toList())
            .stream().collect(Collectors.toMap(Chunk::getId, Function.identity()));
        return citations.stream()
            .filter(c -> chunks.containsKey(c.chunkId()))
            .map(c -> {
                Chunk chunk = chunks.get(c.chunkId());
                return new Source(String.valueOf(c.chunkId()), c.pageStart(),
                    chunk.getHeadingPath(), excerpt(chunk.getContent()));
            })
            .toList();
    }

    private static String excerpt(String content) {
        return content.length() <= EXCERPT_LENGTH ? content : content.substring(0, EXCERPT_LENGTH) + "…";
    }
}
