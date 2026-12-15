package com.ragdesk.platform.knowledge.service;

import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.service.ProductionJobGenerationService;
import com.ragdesk.platform.application.service.ProductionJobTestQueryService;
import com.ragdesk.platform.application.service.ProductionJobTestQueryService.TestStartContext;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.knowledge.KnowledgeErrorCode;
import com.ragdesk.platform.knowledge.dto.ApprovalView;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersion;
import com.ragdesk.platform.knowledge.entity.KnowledgeVersionStatus;
import com.ragdesk.platform.knowledge.entity.TestRun;
import com.ragdesk.platform.knowledge.entity.TestRunStatus;
import com.ragdesk.platform.knowledge.repository.KnowledgeVersionRepository;
import com.ragdesk.platform.knowledge.repository.TestRunRepository;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.token.service.TokenGrantService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 최초 승인 (#46, API-05-08, 상세설계 7장): 한 트랜잭션에서 다시 확인 → 챗봇 켜기 → 기본 토큰 100개 → 작업 완료
// 잠금 순서 bot → room → job → 제출본 (상세설계 16장). 실패하면 전부 롤백 (챗봇·토큰·작업·알림 모두 그대로)
// 두 번째 승인은 409 INVALID_STATE: 작업이 이미 COMPLETED라 INSPECTION 확인에서 막힘 (혜택·알림 재지급 없음)
@Service
@RequiredArgsConstructor
@Transactional
public class ApprovalService {

    private final ProductionJobRepository productionJobRepository;
    private final ProductionJobTestQueryService productionJobTestQueryService;
    private final ProductionJobGenerationService productionJobGenerationService;
    private final TestRunRepository testRunRepository;
    private final KnowledgeVersionRepository knowledgeVersionRepository;
    private final RoomAssignmentService roomAssignmentService;
    private final ChatbotService chatbotService;
    private final TokenGrantService tokenGrantService;

    public ApprovalView approve(LoginUser loginUser, Long jobId) {
        // 챗봇·상담방 ID는 작업이 만들어질 때 정해져 바뀌지 않아서 잠그기 전에 읽어도 됨
        ProductionJob job = productionJobRepository.findById(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        Long botId = job.getBotId();

        chatbotService.lockBot(botId);
        roomAssignmentService.claimForAction(loginUser, job.getRoomId()); // 담당 확인 (비담당이면 ROOM_ASSIGNED_TO_OTHER)
        TestStartContext ctx = productionJobTestQueryService.lockAndReadForTestStart(jobId); // 작업·제출본 잠금 + 최신 값
        if (ctx.status() != ProductionJobStatus.INSPECTION) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        TestRun run = requirePassedForCurrent(ctx);

        chatbotService.activateVersion(botId, run.getKnowledgeVersionId(), run.getSettingId()); // ISSUED + 활성 포인터
        tokenGrantService.grantBasic(botId); // 챗봇당 1번만 (grant_key)
        // 작업 COMPLETED + 업무 이벤트(담당자·후보·테스트) + 고객 알림 1번 + 커밋 뒤 신호 (#214 application 계약)
        productionJobGenerationService.markCompleted(jobId, loginUser.id(), run.getKnowledgeVersionId(), run.getId());

        productionJobRepository.flush(); // DB가 채우는 updatedAt을 응답에 반영
        // 표시 문구 계산(ProductionJobQueryService)은 공개 계약이 아니라서, 승인 성공 = COMPLETED인 이 자리만 직접 씀
        JobView view = new JobView(job.getId().toString(), job.getKind(), botId.toString(), job.getRoomId().toString(),
            job.getStatus(), "제작 완료", loginUser.id().toString(), job.getCreatedAt(), job.getUpdatedAt());
        return new ApprovalView(view, botId.toString(), run.getKnowledgeVersionId().toString());
    }

    // 최신 테스트가 통과했고, 그 뒤로 질문·후보 설정·후보 지식이 바뀌지 않았는지 (상세설계 7장 "후보 변경 후 과거 PASS 승인 거절")
    private TestRun requirePassedForCurrent(TestStartContext ctx) {
        TestRun run = testRunRepository.findTopByJobIdOrderByIdDesc(ctx.jobId())
            .orElseThrow(() -> new BusinessException(KnowledgeErrorCode.TEST_NOT_PASSED));
        boolean passed = run.getStatus() == TestRunStatus.SUCCEEDED && Boolean.TRUE.equals(run.getPassed());
        boolean sameQuestions = run.getQuestionRevision() == ctx.questionRevision();
        boolean sameSetting = run.getSettingId().equals(ctx.candidateSettingId());
        KnowledgeVersion version = knowledgeVersionRepository.findById(run.getKnowledgeVersionId()).orElseThrow();
        boolean currentVersion = version.getStatus() == KnowledgeVersionStatus.READY
            && version.getSubmissionId().equals(ctx.currentSubmissionId());
        if (!(passed && sameQuestions && sameSetting && currentVersion)) {
            throw new BusinessException(KnowledgeErrorCode.TEST_NOT_PASSED);
        }
        return run;
    }
}
