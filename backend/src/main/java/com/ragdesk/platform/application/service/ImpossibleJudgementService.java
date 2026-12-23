package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.ImpossibleView;
import com.ragdesk.platform.application.dto.JobDetail;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.ProductionJobStatus;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.payment.refund.service.RefundAutoRegistrationService;
import com.ragdesk.platform.support.service.RoomAssignmentService;
import com.ragdesk.platform.support.service.SupportRoomService;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 제작 불가 판정·철회 (#80, API-05-09·10, F-GEN-011).
 *
 * <p>판정: 결제 뒤 아직 완료되지 않은 작업을 운영자가 "플랫폼 귀책으로 만들 수 없음"으로 판정하면
 * 작업이 IMPOSSIBLE이 되고 환불 요청이 한 번 자동 등록된다. PG 환불은 운영자가 환불 화면에서 승인해야 실행된다.
 * 철회: PG가 시작되기 전에만 가능. 환불 요청을 끝내고 작업을 판정 전 상태로 되돌린다.
 *
 * <p>잠금 순서 bot → room(담당 확인) → job → (환불 쪽) payment → refund_request. 환불 요청 등록·철회는
 * {@link RefundAutoRegistrationService}가 같은 트랜잭션 안에서 하므로, 하나라도 실패하면 전부 롤백된다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class ImpossibleJudgementService {

    private final AccountService accountService;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventRepository workEventRepository;
    private final ChatbotService chatbotService;
    private final RoomAssignmentService roomAssignmentService;
    private final RefundAutoRegistrationService refundAutoRegistrationService;
    private final WorkEventSignalService workEventSignalService;
    private final NotificationService notificationService;
    private final SupportRoomService supportRoomService;
    private final ProductionJobQueryService productionJobQueryService;
    private final EntityManager entityManager;

    public ImpossibleView judge(LoginUser admin, Long jobId, String reason) {
        accountService.requireActiveAdmin(admin);
        ProductionJob job = lockJob(admin, jobId);

        JobTransitionPolicy.requireImpossibleJudgement(job.getStatus());
        Long paymentId = job.getPaidPaymentId();
        if (paymentId == null) {
            // 결제 전 작업은 환불할 돈이 없으므로 제작 불가가 아니라 신청 취소 대상
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        String normalizedReason = reason.strip();
        ProductionJobStatus fromStatus = job.getStatus();
        job.markImpossible(); // 상태 IMPOSSIBLE + 판정 전 상태 보관 + 회차 +1
        long refundId = refundAutoRegistrationService.registerImpossible(
            job.getBotId(), jobId, job.getImpossibleRound(), paymentId, normalizedReason);
        WorkEvent event = workEventRepository.save(WorkEvent.impossibleJudged(
            jobId, admin.id(), fromStatus, normalizedReason, job.getImpossibleRound()));
        notifyCustomer(job, event, "제작이 어려워 환불 절차를 진행합니다. 운영자 승인 후 환불됩니다.");
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), jobId);

        return new ImpossibleView(jobView(admin, jobId), String.valueOf(refundId));
    }

    public JobView withdraw(LoginUser admin, Long jobId, String reason) {
        accountService.requireActiveAdmin(admin);
        ProductionJob job = lockJob(admin, jobId);

        JobTransitionPolicy.requireImpossibleWithdrawal(job.getStatus());

        // PG가 이미 시작됐으면 환불 쪽이 INVALID_STATE로 거절하고, 요청이 없으면 RESOURCE_NOT_FOUND
        int round = job.getImpossibleRound();
        refundAutoRegistrationService.withdrawImpossible(job.getBotId(), jobId, round);
        job.resumeFromImpossible();
        WorkEvent event = workEventRepository.save(WorkEvent.impossibleWithdrawn(
            jobId, admin.id(), job.getStatus(), reason.strip(), round));
        notifyCustomer(job, event, "제작 불가 판정이 철회되어 챗봇 제작이 이어집니다.");
        workEventSignalService.appendWorkEventSignal(job.getRoomId(), jobId);

        return jobView(admin, jobId);
    }

    // bot → room(담당 확인) → job 순서로 잠근다. 작업 엔티티는 잠금 뒤에 처음 읽어서 항상 최신 값이다.
    // 챗봇·상담방 ID는 작업이 만들어질 때 정해져 바뀌지 않으므로 값만 먼저 읽어도 된다 (엔티티를 먼저 읽지 않음).
    private ProductionJob lockJob(LoginUser admin, Long jobId) {
        Long botId = productionJobRepository.findBotIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        chatbotService.lockBot(botId);
        roomAssignmentService.claimForAction(admin, roomId); // 담당이 다르면 ROOM_ASSIGNED_TO_OTHER
        ProductionJob job = productionJobRepository.findByIdForUpdate(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        return job;
    }

    // 고객(워크스페이스 소유자)에게 사이트 알림 1건. 이벤트 키가 판정 회차마다 하나라 같은 판정은 한 번만 저장됨.
    // 사유는 운영자만 보는 정보라 알림에는 넣지 않는다
    private void notifyCustomer(ProductionJob job, WorkEvent event, String message) {
        Long workspaceId = supportRoomService.requireWorkspaceId(job.getRoomId());
        Long customerId = accountService.requireWorkspaceOwnerId(workspaceId);
        notificationService.recordOnce(
            customerId,
            event.getEventKey(),
            NotificationType.PRODUCTION_IMPOSSIBLE,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, job.getId()),
            message
        );
    }

    // 응답용 작업 정보. 표시 문구는 조회 서비스와 같은 규칙을 쓰려고 그쪽을 다시 호출
    private JobView jobView(LoginUser admin, Long jobId) {
        entityManager.flush(); // 바뀐 상태를 DB에 반영한 뒤 조회
        return switch (productionJobQueryService.getJob(admin, jobId)) {
            case JobDetail.Admin detail -> detail.job();
            case JobDetail.Customer detail -> detail.job();
        };
    }
}
