package com.ragdesk.platform.support.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class SupportRoomTest {

    @Test
    void keepsLastActivityTimeWhenTheNextMessageHasAnEarlierTimestamp() {
        Instant createdAt = Instant.parse("2026-12-07T01:00:00Z");
        Instant latestActivity = createdAt.plusSeconds(10);
        SupportRoom room = SupportRoom.createProductionRoom(1L, 2L, createdAt);

        long firstSeq = room.recordMessage(latestActivity, false);
        long secondSeq = room.recordMessage(createdAt.plusSeconds(5), false);

        assertThat(firstSeq).isEqualTo(1L);
        assertThat(secondSeq).isEqualTo(2L);
        assertThat(room.getNextSeq()).isEqualTo(3L);
        assertThat(room.getLastActivityAt()).isEqualTo(latestActivity);
    }
}
