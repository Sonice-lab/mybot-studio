package com.ragdesk.platform.support.dto;

import com.ragdesk.platform.support.entity.SupportMessage;
import com.ragdesk.platform.support.entity.SupportRoom;
import com.ragdesk.platform.support.entity.SupportRoomStatus;
import com.ragdesk.platform.support.entity.SupportRoomType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;

public class SupportRoomResponse {

    @Data
    public static class RoomView {
        private String id;
        private SupportRoomType type;
        private SupportRoomStatus status;
        private Instant lastActivityAt;
        private Instant lastAdminActionAt;

        @Builder
        public RoomView(SupportRoom room) {
            this.id = room.getId().toString();
            this.type = room.getType();
            this.status = room.getStatus();
            this.lastActivityAt = room.getLastActivityAt();
            this.lastAdminActionAt = room.getLastAdminActionAt();
        }
    }

    @Data
    public static class MessageDto {
        private String id;
        private String seq;
        private String senderId;
        private String text;
        private Instant createdAt;

        @Builder
        public MessageDto(SupportMessage message) {
            this.id = message.getId().toString();
            this.seq = message.getSeq().toString();
            this.senderId = message.getSender().getId().toString();
            this.text = message.getBody();
            this.createdAt = message.getCreatedAt();
        }
    }

    @Data
    @AllArgsConstructor
    public static class MessageListDto {
        private List<MessageDto> messages;
        private boolean hasMore;
    }

    public record RoomListDto(
        List<RoomView> items, String nextCursor, boolean hasMore) {}
}
