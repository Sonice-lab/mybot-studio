package com.ragdesk.platform.notification.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.notification.dto.NotificationListView;
import com.ragdesk.platform.notification.dto.NotificationView;
import com.ragdesk.platform.notification.entity.Notification;
import com.ragdesk.platform.notification.repository.NotificationRepository;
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

// 알림 조회·확인 처리 (API-09-01 ~ 09-03)
// NotificationService(다른 모듈용 저장 계약)와 나눔: 이쪽은 컨트롤러 전용
// GET은 아무것도 바꾸지 않음. 확인 처리는 acknowledge(실제 화면에 표시된 ID)로만 (BR-NOT-01)
@Service
@RequiredArgsConstructor
public class NotificationQueryService {

    private static final int DEFAULT_LIMIT = 30; // api.md 2장: 기본 30, 최대 100
    private static final int MAX_LIMIT = 100;

    private final AccountService accountService;
    private final NotificationRepository notificationRepository;
    private final Clock clock;

    // API-09-01
    @Transactional(readOnly = true)
    public NotificationListView list(LoginUser loginUser, String cursor, Integer requestedLimit) {
        accountService.requireActiveMember(loginUser);
        Long memberId = loginUser.id();

        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        Cursor position = cursor == null ? null : decode(cursor);

        // limit + 1건을 읽어 다음 페이지가 있는지 판단
        List<Notification> rows = notificationRepository.findPage(memberId,
                position == null ? null : position.createdAt(),
                position == null ? null : position.id(),
                PageRequest.of(0, limit + 1));
        boolean hasMore = rows.size() > limit;
        List<Notification> page = rows.subList(0, Math.min(rows.size(), limit));

        List<NotificationView> items = page.stream().map(NotificationView::from).toList();
        String nextCursor = hasMore ? encode(page.getLast()) : null;
        long unreadCount = notificationRepository.countByMemberIdAndReadAtIsNull(memberId);
        return new NotificationListView(items, nextCursor, unreadCount);
    }

    // API-09-02 (30초 폴링). 확인 처리하지 않음
    @Transactional(readOnly = true)
    public long unreadCount(LoginUser loginUser) {
        accountService.requireActiveMember(loginUser);
        return notificationRepository.countByMemberIdAndReadAtIsNull(loginUser.id());
    }

    // API-09-03. 본인 알림 중 아직 미확인인 것만 read_at 기록
    @Transactional
    public void acknowledge(LoginUser loginUser, List<Long> ids) {
        accountService.requireActiveMember(loginUser);
        if (ids.isEmpty()) {
            return;
        }
        notificationRepository.markRead(loginUser.id(), ids, clock.instant());
    }

    // cursor: "createdAt|id"를 Base64url로 감싼 불투명 문자열 (SupportRoomService와 같은 방식)
    private record Cursor(Instant createdAt, long id) {}

    private String encode(Notification last) {
        String value = last.getCreatedAt() + "|" + last.getId();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private Cursor decode(String cursor) {
        try {
            String value = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = value.split("\\|", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("invalid notification cursor");
            }
            long id = Long.parseLong(parts[1]);
            if (id < 1) {
                throw new IllegalArgumentException("invalid notification cursor id");
            }
            return new Cursor(Instant.parse(parts[0]), id);
        } catch (IllegalArgumentException | DateTimeParseException e) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }
}
