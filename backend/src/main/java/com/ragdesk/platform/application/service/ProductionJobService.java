package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.entity.WorkEvent;
import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.WorkEventRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.support.service.SupportRoomService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ProductionJobService {

    private final AccountService accountService;
    private final ChatbotService chatbotService;
    private final SupportRoomService supportRoomService;
    private final ProductionJobRepository productionJobRepository;
    private final WorkEventRepository workEventRepository;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Long apply(LoginUser loginUser) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        accountService.lockWorkspace(workspaceId);

        if (productionJobRepository.findActiveInitialJobId(workspaceId).isPresent()) {
            throw new BusinessException(ApplicationErrorCode.INITIAL_JOB_EXISTS);
        }

        Long botId = chatbotService.createCandidateBot(workspaceId);
        Long roomId = supportRoomService.createProductionRoom(workspaceId, botId);
        ProductionJob job = productionJobRepository.save(
            ProductionJob.createInitial(botId, roomId));

        workEventRepository.save(WorkEvent.jobApplied(job.getId(), loginUser.id()));
        return job.getId();
    }
}
