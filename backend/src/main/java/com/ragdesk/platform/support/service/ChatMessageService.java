package com.ragdesk.platform.support.service;

import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.entity.*;
import com.ragdesk.platform.support.error.SupportErrorCode;
import com.ragdesk.platform.support.repository.SupportAssignmentRepository;
import com.ragdesk.platform.support.repository.SupportRoomMessageRepository;
import com.ragdesk.platform.support.repository.SupportRoomRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatMessageService {

    private final AccountService accountService;
    private final SupportRoomRepository roomRepository;
    private final SupportRoomMessageRepository messageRepository;
    private final SupportAssignmentRepository assignmentRepository;
    private final EntityManager entityManager;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public SendResult send(
        Long roomId, LoginUser loginUser, String clientMessageId, String text
    ) {
        if (clientMessageId == null || clientMessageId.isBlank()
            || clientMessageId.length() > 64
            || text == null || text.isBlank() || text.length() > 2000) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        Long senderId = loginUser.id();
        boolean admin = loginUser.role() == Role.ADMIN;
        Long workspaceId = null;

        if (admin) {
            accountService.requireActiveAdmin(loginUser);
        } else {
            workspaceId = accountService.requireWorkspace(loginUser);
        }

        eventPublisher.publishEvent(new BeforeRoomLock(roomId));

        SupportRoom room = roomRepository.findByIdForUpdate(roomId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        if (!admin && !room.getWorkspaceId().equals(workspaceId)) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        var existingMessage = messageRepository.findExistingMessage(
            roomId, senderId, clientMessageId
        );
        if (existingMessage.isPresent()) {
            SupportMessage message = existingMessage.get();
            return new SendResult(message.getId(), message.getSeq());
        }

        if (room.getType() == SupportRoomType.GENERAL
            && room.getStatus() == SupportRoomStatus.CLOSED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }

        Long assignedAdminId = room.getAssignAdminId();
        if (admin && assignedAdminId != null && !senderId.equals(assignedAdminId)) {
            throw new BusinessException(SupportErrorCode.ROOM_ASSIGNED_TO_OTHER);
        }

        Instant now = Instant.now();
        Member sender = entityManager.getReference(Member.class, senderId);

        if (admin && assignedAdminId == null) {
            room.assignAdmin(senderId, now);
            assignmentRepository.save(SupportAssignment.createFirstAdmin()
                .room(room)
                .admin(sender)
                .now(now)
                .build());
        }

        long seq = room.recordMessage(now, admin);
        SupportMessage saved = messageRepository.save(SupportMessage.builder()
            .room(room)
            .sender(sender)
            .seq(seq)
            .clientMessageId(clientMessageId)
            .body(text)
            .now(now)
            .build());

        return new SendResult(saved.getId(), saved.getSeq());
    }

    public record SendResult(long messageId, long seq) {}

    public record BeforeRoomLock(Long roomId) {}
}
