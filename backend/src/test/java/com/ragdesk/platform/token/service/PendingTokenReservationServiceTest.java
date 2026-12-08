package com.ragdesk.platform.token.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.token.service.TokenReservationService.Settlement;
import org.junit.jupiter.api.Test;

// 구현 전 임시 빈은 어떤 입력에도 예약·정산을 통과시키지 않아야 함 (fail-closed)
class PendingTokenReservationServiceTest {

    private final PendingTokenReservationService service = new PendingTokenReservationService();

    @Test
    void reserveNeverPasses() {
        assertThatThrownBy(() -> service.reserve(1L, "request-key", 1L, 1L))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessage(PendingTokenReservationService.NOT_IMPLEMENTED);
    }

    @Test
    void settleNeverPasses() {
        assertThatThrownBy(() -> service.settle(1L, Settlement.CONFIRM))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessage(PendingTokenReservationService.NOT_IMPLEMENTED);
    }
}
