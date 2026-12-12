package com.ragdesk.platform.support.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.application.dto.WorkEventView;
import com.ragdesk.platform.application.service.WorkEventQueryService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.support.dto.SupportRoomResponse;
import com.ragdesk.platform.support.entity.SupportMessage;
import com.ragdesk.platform.support.entity.SupportRoom;
import com.ragdesk.platform.support.entity.SupportRoomStatus;
import com.ragdesk.platform.support.entity.SupportRoomType;
import com.ragdesk.platform.support.repository.SupportRoomMessageRepository;
import com.ragdesk.platform.support.repository.SupportRoomRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SupportRoomService {

    private static final int MAX_MESSAGE_LIMIT = 100;

    private final SupportRoomRepository supportRoomRepository;
    private final SupportRoomMessageRepository supportRoomMessageRepository;
    private final AccountService accountService;
    private final Clock clock;
    private final WorkEventQueryService workEventQueryService;

    // A. 제작 상담 채팅방 개설
    @Transactional
    public Long createProductionRoom(Long workspaceId, Long botId) {
        SupportRoom room = SupportRoom.createProductionRoom(
            workspaceId, botId, clock.instant()
        );
        return supportRoomRepository.save(room).getId();
    }

    // B. 채팅방 상세 조회
    public SupportRoomResponse.RoomView getRoomDetail(Long roomId, LoginUser loginUser) {
        SupportRoom room = findAccessibleRoom(roomId, loginUser);

        return toRoomViews(List.of(room), loginUser).getFirst();
    }

    // C. 최근 메시지 조회
    public SupportRoomResponse.MessageListDto getRoomMessage(
        Long roomId, LoginUser loginUser, long afterSeq, int limit
    ) {
        if (afterSeq < 0 || limit < 1 || limit > MAX_MESSAGE_LIMIT) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        findAccessibleRoom(roomId, loginUser);

        List<SupportMessage> rows = supportRoomMessageRepository.findMessagesAfter(
            roomId, afterSeq, PageRequest.of(0, limit + 1)
        );

        boolean hasMore = rows.size() > limit;
        List<SupportRoomResponse.MessageDto> messages = rows.stream()
            .limit(limit)
            .map(SupportRoomResponse.MessageDto::new)
            .toList();

        return new SupportRoomResponse.MessageListDto(messages, hasMore);
    }

    // D. 상담방 접근 권한 확인 후 역할별 업무 카드 이력 조회
    public CursorPage<WorkEventView> getRoomWorkEvents(
        Long roomId, LoginUser loginUser, String cursor
    ) {
        findAccessibleRoom(roomId, loginUser);
        return workEventQueryService.findByRoom(roomId, loginUser.role(), cursor);
    }

    // D-1. 상담방 접근 권한 검증
    public void requireRoomAccess(Long roomId, LoginUser loginUser) {
        findAccessibleRoom(roomId, loginUser);
    }

    // D-2. 사용자 역할과 워크스페이스에 따른 접근 범위 확인
    private SupportRoom findAccessibleRoom(Long roomId, LoginUser loginUser) {
        if (loginUser.role() == Role.ADMIN) {
            accountService.requireActiveAdmin(loginUser);
            return findAccessibleRoom(roomId, null, true);
        }

        Long workspaceId = accountService.requireWorkspace(loginUser);
        return findAccessibleRoom(roomId, workspaceId, false);
    }

    // D-3. 접근 가능한 상담방 조회
    private SupportRoom findAccessibleRoom(Long roomId, Long workspaceId, boolean canReadAsAdmin) {
        SupportRoom room = supportRoomRepository.findById(roomId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        boolean ownsRoom = workspaceId != null && workspaceId.equals(room.getWorkspaceId());

        if (!ownsRoom && !canReadAsAdmin) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        return room;
    }

    // E. 채팅방 목록 조회
    public SupportRoomResponse.RoomListDto getRoomList(
        LoginUser loginUser,
        SupportRoomType type,
        SupportRoomStatus status,
        String cursor,
        Integer requestedLimit
    ) {
        boolean admin = loginUser.role() == Role.ADMIN;
        Long workspaceId = null;

        if (admin) {
            accountService.requireActiveAdmin(loginUser);
        } else {
            workspaceId = accountService.requireWorkspace(loginUser);
        }

        int limit = requestedLimit == null ? (admin ? 5 : 20) : requestedLimit;
        if (limit < 1 || limit > 100) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        String filters = (type == null ? "" : type.name()) + "|"
            + (status == null ? "" : status.name());
        RoomCursor position = cursor == null ? null : decodeRoomCursor(cursor, filters);

        List<SupportRoom> rows = supportRoomRepository.findRoomPage(
            workspaceId,
            type,
            status,
            position == null ? null : position.lastActivityAt(),
            position == null ? null : position.id(),
            PageRequest.of(0, limit + 1)
        );

        boolean hasMore = rows.size() > limit;
        List<SupportRoom> page = rows.subList(0, Math.min(rows.size(), limit));
        List<SupportRoomResponse.RoomView> items = toRoomViews(page, loginUser);

        String nextCursor = hasMore ? encodeRoomCursor(page.getLast(), filters) : null;
        return new SupportRoomResponse.RoomListDto(items, nextCursor, hasMore);
    }

    // E-1. 상담방별 마지막 메시지와 담당자 정보 조회
    private List<SupportRoomResponse.RoomView> toRoomViews(
        List<SupportRoom> rooms, LoginUser loginUser
    ) {
        if (rooms.isEmpty()) {
            return List.of();
        }

        List<Long> roomIds = rooms.stream()
            .map(SupportRoom::getId)
            .toList();

        Map<Long, SupportMessage> lastMessages = supportRoomMessageRepository
            .findLastMessages(roomIds)
            .stream()
            .collect(Collectors.toMap(
                message -> message.getRoom().getId(),
                Function.identity()
            ));

        List<Long> adminIds = rooms.stream()
            .map(SupportRoom::getAssignedAdminId)
            .filter(id -> id != null)
            .distinct()
            .toList();

        Map<Long, String> adminNames = adminIds.isEmpty()
            ? Map.of()
            : accountService.findAdminNames(adminIds);

        return rooms.stream()
            .map(room -> toRoomView(room, loginUser, lastMessages.get(room.getId()), adminNames))
            .toList();
    }

    // E-2. 상담방 응답 및 메시지 전송 가능 여부 구성
    private SupportRoomResponse.RoomView toRoomView(
        SupportRoom room,
        LoginUser loginUser,
        SupportMessage lastMessage,
        Map<Long, String> adminNames
    ) {
        Long assignedAdminId = room.getAssignedAdminId();
        SupportRoomResponse.AssignedAdmin assignedAdmin = assignedAdminId == null
            ? null
            : new SupportRoomResponse.AssignedAdmin(
            assignedAdminId.toString(), adminNames.get(assignedAdminId)
        );

        boolean closedGeneralRoom = room.getType() == SupportRoomType.GENERAL
            && room.getStatus() == SupportRoomStatus.CLOSED;
        boolean canSend = !closedGeneralRoom
            && (loginUser.role() == Role.CLIENT
            || assignedAdminId == null
            || assignedAdminId.equals(loginUser.id()));

        return new SupportRoomResponse.RoomView(
            room.getId().toString(),
            room.getType(),
            room.getStatus(),
            room.getLastActivityAt(),
            room.getLastAdminActionAt(),
            assignedAdmin,
            canSend,
            lastMessage == null ? null : new SupportRoomResponse.MessageDto(lastMessage),
            lastMessage == null ? "0" : lastMessage.getSeq().toString()
        );
    }

    private record RoomCursor(Instant lastActivityAt, long id) {}

    // E-3. 마지막 상담방과 조회 조건을 포함한 커서 생성
    private String encodeRoomCursor(SupportRoom lastRoom, String filters) {
        String value = lastRoom.getLastActivityAt() + "|" + lastRoom.getId() + "|" + filters;
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    // E-4. 상담방 커서 해석 및 조회 조건 검증
    private RoomCursor decodeRoomCursor(String cursor, String filters) {
        try {
            String value = new String(
                Base64.getUrlDecoder().decode(cursor),
                StandardCharsets.UTF_8
            );
            String[] parts = value.split("\\|", 3);
            if (parts.length != 3 || !filters.equals(parts[2])) {
                throw new IllegalArgumentException("Invalid room cursor filters");
            }

            long id = Long.parseLong(parts[1]);
            if (id < 1) {
                throw new IllegalArgumentException("Invalid room cursor id");
            }

            return new RoomCursor(Instant.parse(parts[0]), id);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    // F. 상담방의 워크스페이스 ID 조회
    // 호출자가 상담방 접근 권한 또는 업무 조작 권한을 먼저 확인해야 한다.
    // 상담방이 없으면 RESOURCE_NOT_FOUND를 던진다.
    public Long requireWorkspaceId(Long roomId) {
        return supportRoomRepository.findById(roomId)
            .map(SupportRoom::getWorkspaceId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    // G. 상담방 담당 운영자 ID 조회
    // 상담방이 없으면 RESOURCE_NOT_FOUND를 던지고, 미배정이면 null을 반환한다.
    public Long findAssignedAdminId(Long roomId) {
        SupportRoom room = supportRoomRepository.findById(roomId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        return room.getAssignedAdminId();
    }
}
