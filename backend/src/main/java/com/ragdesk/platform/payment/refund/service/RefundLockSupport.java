package com.ragdesk.platform.payment.refund.service;

import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundRequest;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.repository.RefundRequestRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

// 반려·취소가 같이 쓰는 잠금과 차단 해제
// public이 없는 클래스: 같은 service 패키지 안에서만 쓰라는 뜻
@Component
class RefundLockSupport {

    private static final List<RefundStatus> BLOCK_RELEASED =
        Arrays.stream(RefundStatus.values()).filter(RefundStatus::releasesBlock).toList();

    private final RefundRequestRepository requestRepository;
    private final ChatbotService chatbotService;
    private final EntityManager entityManager;

    RefundLockSupport(RefundRequestRepository requestRepository, ChatbotService chatbotService,
                      EntityManager entityManager) {
        this.requestRepository = requestRepository;
        this.chatbotService = chatbotService;
        this.entityManager = entityManager;
    }

    // 1차 캐시에 이미 있는 행이면 findById는 옛 값을 돌려줌
    // → refresh로 DB에서 잠금(SELECT … FOR UPDATE)과 함께 다시 읽어 최신 상태로 덮어씀
    RefundRequest lock(long refundId) {
        RefundRequest request = requestRepository.findById(refundId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        return request;
    }

    // 같은 챗봇에 진행 중인 다른 환불이 없을 때만 차단 해제
    void releaseBlockIfIdle(long botId, long refundId) {
        if (!requestRepository.existsOtherBlocking(botId, refundId, BLOCK_RELEASED, RefundKind.GENERAL_TOKEN)) {
            chatbotService.setRefundBlock(botId, false);
        }
    }
}
