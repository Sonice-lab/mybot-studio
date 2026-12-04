package com.ragdesk.platform.chatbot.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDateTime;

@Table(name = "bot_origins")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BotOrigin {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long botId;

    @Column(nullable = false, length = 512)
    private String origin;


    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    public BotOrigin(Long botId, String origin, Instant now) {
        this.botId = botId;
        this.origin = origin;
        this.createdAt = now;
    }
}
