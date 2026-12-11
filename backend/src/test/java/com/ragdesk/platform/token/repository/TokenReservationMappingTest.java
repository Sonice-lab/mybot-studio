package com.ragdesk.platform.token.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.token.TokenTestFixture;
import com.ragdesk.platform.token.entity.TokenLot;
import com.ragdesk.platform.token.entity.TokenReservation;
import com.ragdesk.platform.token.entity.TokenReservationStatus;
import com.ragdesk.platform.token.entity.TokenWallet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

// TokenReservation ↔ V2 테이블 매핑(ddl-auto: validate 통과)과 중복 방지 UK 확인
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TokenReservationMappingTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final Duration TTL = Duration.ofSeconds(90);

    @Autowired TokenWalletRepository walletRepository;
    @Autowired TokenLotRepository lotRepository;
    @Autowired TokenReservationRepository reservationRepository;
    @Autowired JdbcTemplate jdbc;

    private TokenTestFixture fixture;
    private long lotId;

    @BeforeEach
    void setUp() {
        fixture = TokenTestFixture.create(jdbc);
        TokenWallet wallet = walletRepository.saveAndFlush(TokenWallet.open(fixture.botId, NOW));
        lotId = lotRepository.saveAndFlush(TokenLot.basic(wallet.getId(), 100, "mapping-" + fixture.botId, NOW)).getId();
    }

    @AfterEach
    void tearDown() {
        fixture.delete();
    }

    @Test
    void 예약을_저장하고_요청_키로_다시_찾는다() {
        reservationRepository.saveAndFlush(reservation("request-1"));

        TokenReservation found = reservationRepository.findByBotIdAndRequestKey(fixture.botId, "request-1").orElseThrow();
        assertThat(found.getStatus()).isEqualTo(TokenReservationStatus.RESERVED);
        assertThat(found.getLotId()).isEqualTo(lotId);
        assertThat(found.getKnowledgeVersionId()).isEqualTo(fixture.knowledgeVersionId);
        assertThat(found.getSettingId()).isEqualTo(fixture.settingId);
        assertThat(found.getExpiresAt()).isEqualTo(NOW.plus(TTL));
        assertThat(found.getSettledAt()).isNull();
    }

    @Test
    void 같은_챗봇의_같은_요청_키는_두_번_저장되지_않는다() {
        reservationRepository.saveAndFlush(reservation("request-dup"));

        assertThatThrownBy(() -> reservationRepository.saveAndFlush(reservation("request-dup")))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 정산은_예약_중일_때_한_번만_된다() {
        TokenReservation reservation = reservation("request-settle");
        reservation.confirm(NOW);

        assertThat(reservation.getStatus()).isEqualTo(TokenReservationStatus.CONFIRMED);
        assertThat(reservation.getSettledAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> reservation.returnToWallet(NOW)).isInstanceOf(IllegalStateException.class);
    }

    private TokenReservation reservation(String requestKey) {
        return TokenReservation.reserve(lotId, fixture.botId, requestKey, fixture.knowledgeVersionId,
            fixture.settingId, NOW, TTL);
    }
}
