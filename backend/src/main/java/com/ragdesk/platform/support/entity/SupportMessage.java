package com.ragdesk.platform.support.entity;

import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// support_messages 테이블 — 담당 #40. 채울 때 @Entity 추가 (빈 클래스에 붙이면 ddl-auto: validate에서 기동 실패)
@Entity
@NoArgsConstructor
@Getter
@Table(name = "support_messages")
public class SupportMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "room_id", nullable = false)
    private SupportRoom room;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    @Column(name = "seq", nullable = false)
    private Long seq;

    @Column(length = 64, nullable = false)
    private String clientMessageId;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String body;


    @Builder
    private SupportMessage(
        SupportRoom room, Long senderId, Long seq, String clientMessageId, String body, Instant now
    ) {
        this.room = room;
        this.senderId = senderId;
        this.seq = seq;
        this.clientMessageId = clientMessageId;
        this.body = body;
        this.createdAt = now;
    }
}
