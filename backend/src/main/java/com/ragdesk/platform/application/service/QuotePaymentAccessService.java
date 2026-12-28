package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.PayableQuote;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.QuoteRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class QuotePaymentAccessService {

    private final QuoteRepository quoteRepository;
    private final ProductionJobRepository productionJobRepository;
    private final SupportRoomService supportRoomService;
    private final ChatbotService chatbotService;
    private final QuoteService quoteService;

    // #370 운영자 주문 상세에서 결제 당시 견적에 연결된 제작 작업을 조회한다.
    @Transactional(readOnly = true)
    public Optional<Long> findProductionJobId(Long quoteId) {
        return quoteRepository.findJobIdByQuoteId(quoteId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public OrderSource prepareQuoteOrder(LoginUser actor, Long quoteId) {
        if (actor == null) {
            throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
        }
        if (actor.role() != Role.CLIENT) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }

        Long jobId = quoteRepository.findJobIdByQuoteId(quoteId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        supportRoomService.requireRoomAccess(roomId, actor);

        Long botId = productionJobRepository.findBotIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        chatbotService.lockBot(botId);
        PayableQuote quote = quoteService.validatePayableQuote(quoteId);
        return new OrderSource(botId, quote);
    }

    public record OrderSource(Long botId, PayableQuote quote) {
    }
}
