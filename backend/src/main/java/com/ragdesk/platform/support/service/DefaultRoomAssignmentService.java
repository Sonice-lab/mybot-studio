package com.ragdesk.platform.support.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.support.entity.SupportAssignment;
import com.ragdesk.platform.support.error.SupportErrorCode;
import com.ragdesk.platform.support.repository.SupportAssignmentRepository;
import com.ragdesk.platform.support.repository.SupportRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class DefaultRoomAssignmentService implements RoomAssignmentService {

    private final AccountService accountService;
    private final SupportRoomRepository roomRepository;
    private final SupportAssignmentRepository assignmentRepository;
    private final Clock clock;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void claimForAction(LoginUser actor, Long roomId) {
        accountService.requireActiveAdmin(actor);

        var room = roomRepository.findByIdForUpdate(roomId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        Long adminId = actor.id();
        Long assignedAdminId = room.getAssignedAdminId();
        if (assignedAdminId != null && !assignedAdminId.equals(adminId)) {
            throw new BusinessException(SupportErrorCode.ROOM_ASSIGNED_TO_OTHER);
        }

        Instant now = clock.instant();
        if (assignedAdminId == null) {
            room.assignAdmin(adminId, now);
            assignmentRepository.save(SupportAssignment.createFirstAdmin()
                .room(room)
                .adminId(adminId)
                .now(now)
                .build());
        }

        room.recordAdminAction(now);
    }
}
