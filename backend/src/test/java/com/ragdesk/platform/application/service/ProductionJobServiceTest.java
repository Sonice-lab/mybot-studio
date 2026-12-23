package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.JobView;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.error.InitialJobExistsException;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.notification.service.NotificationService;
import com.ragdesk.platform.notification.service.NotificationTarget;
import com.ragdesk.platform.notification.service.NotificationTargetType;
import com.ragdesk.platform.notification.service.NotificationType;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductionJobServiceTest {

    private final LoginUser customer = new LoginUser(11L, Role.CLIENT);
    private final Long workspaceId = 21L;

    @Mock private AccountService accountService;
    @Mock private ChatbotService chatbotService;
    @Mock private SupportRoomService supportRoomService;
    @Mock private ProductionJobRepository productionJobRepository;
    @Mock private WorkEventRepository workEventRepository;
    @Mock private NotificationService notificationService;
    @Mock private JobNotificationLabeler jobNotificationLabeler;

    @InjectMocks private ProductionJobService service;

    @Test
    void 최초_제작_신청은_작업과_이력과_알림을_생성한다() {
        when(accountService.requireWorkspace(customer)).thenReturn(workspaceId);
        when(productionJobRepository.findActiveInitialJob(workspaceId))
            .thenReturn(Optional.empty());
        when(chatbotService.createCandidateBot(workspaceId)).thenReturn(31L);
        when(supportRoomService.createProductionRoom(workspaceId, 31L)).thenReturn(41L);
        when(productionJobRepository.save(any(ProductionJob.class))).thenAnswer(invocation -> {
            ProductionJob job = invocation.getArgument(0);
            ReflectionTestUtils.setField(job, "id", 51L);
            return job;
        });

        when(jobNotificationLabeler.label(51L, 31L)).thenReturn("홍길동 · 제작 #51");

        JobView result = service.apply(customer);

        assertThat(result.id()).isEqualTo("51");
        assertThat(result.botId()).isEqualTo("31");
        assertThat(result.roomId()).isEqualTo("41");
        assertThat(result.status().name()).isEqualTo("CONSULTING");
        verify(workEventRepository).save(any(WorkEvent.class));
        verify(notificationService).recordOnceForActiveAdmins(
            "job-applied:51",
            NotificationType.PRODUCTION_REQUESTED,
            new NotificationTarget(NotificationTargetType.PRODUCTION_JOB, 51L),
            "새로운 제작 신청이 접수되었습니다. (홍길동 · 제작 #51)"
        );
    }

    @Test
    void 진행_중인_최초_작업이_있으면_기존_작업과_상담방을_알린다() {
        ProductionJob existing = ProductionJob.createInitial(31L, 41L);
        ReflectionTestUtils.setField(existing, "id", 51L);
        when(accountService.requireWorkspace(customer)).thenReturn(workspaceId);
        when(productionJobRepository.findActiveInitialJob(workspaceId))
            .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.apply(customer))
            .isInstanceOfSatisfying(InitialJobExistsException.class, failure -> {
                assertThat(failure.errorCode()).isEqualTo(ApplicationErrorCode.INITIAL_JOB_EXISTS);
                assertThat(failure.jobId()).isEqualTo("51");
                assertThat(failure.roomId()).isEqualTo("41");
            });

        var order = inOrder(accountService, productionJobRepository);
        order.verify(accountService).requireWorkspace(customer);
        order.verify(accountService).lockWorkspace(workspaceId);
        order.verify(productionJobRepository).findActiveInitialJob(workspaceId);
        order.verifyNoMoreInteractions();
        verifyNoInteractions(chatbotService, supportRoomService, workEventRepository, notificationService);
    }
}
