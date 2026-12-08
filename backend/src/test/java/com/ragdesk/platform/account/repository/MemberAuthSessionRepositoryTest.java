package com.ragdesk.platform.account.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.auth.RefreshTokenCodec;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberAuthSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class MemberAuthSessionRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-12-07T01:00:00Z");
    private static final Instant ABSOLUTE = T0.plus(Duration.ofDays(7));

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberAuthSessionRepository sessionRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndReadsBinaryColumns() {
        Long memberId = savedMember("as-1");
        byte[] sid = RefreshTokenCodec.newSessionId();
        byte[] hash = RefreshTokenCodec.hash(RefreshTokenCodec.newToken());

        sessionRepository.saveAndFlush(MemberAuthSession.start(memberId, sid, hash, T0, ABSOLUTE));
        entityManager.clear(); // 1차 캐시를 비워 DB에서 실제로 다시 읽게 함

        MemberAuthSession found = sessionRepository.findById(memberId).orElseThrow();
        assertThat(found.getSessionId()).isEqualTo(sid);
        assertThat(found.getExpiresAt()).isEqualTo(ABSOLUTE);
        assertThat(found.isCurrent(sid, T0.plusSeconds(60))).isTrue();
        assertThat(sessionRepository.findByRefreshTokenHash(hash)).isPresent();
    }

    @Test
    void restartReplacesSessionSoOldTokenIsNoLongerCurrent() {
        Long memberId = savedMember("as-2");
        byte[] oldSid = RefreshTokenCodec.newSessionId();
        byte[] oldHash = RefreshTokenCodec.hash(RefreshTokenCodec.newToken());
        sessionRepository.saveAndFlush(MemberAuthSession.start(memberId, oldSid, oldHash, T0, ABSOLUTE));

        byte[] newSid = RefreshTokenCodec.newSessionId();
        byte[] newHash = RefreshTokenCodec.hash(RefreshTokenCodec.newToken());
        Instant later = T0.plus(Duration.ofDays(1));
        sessionRepository.findById(memberId).orElseThrow()
            .restart(newSid, newHash, later, later.plus(Duration.ofDays(7))); // 변경 감지로 UPDATE
        sessionRepository.flush();
        entityManager.clear();

        MemberAuthSession found = sessionRepository.findById(memberId).orElseThrow();
        assertThat(found.isCurrent(oldSid, later)).isFalse(); // 다른 기기의 이전 로그인 토큰은 거절
        assertThat(found.isCurrent(newSid, later)).isTrue();
        assertThat(sessionRepository.findByRefreshTokenHash(oldHash)).isEmpty();
        assertThat(sessionRepository.count()).isPositive();
    }

    @Test
    void startingTwiceForSameMemberViolatesPrimaryKey() {
        // 이미 행이 있으면 start가 아니라 restart를 써야 한다는 것을 DB가 막아 줌
        Long memberId = savedMember("as-3");
        sessionRepository.saveAndFlush(MemberAuthSession.start(memberId, RefreshTokenCodec.newSessionId(),
            RefreshTokenCodec.hash(RefreshTokenCodec.newToken()), T0, ABSOLUTE));
        entityManager.clear();

        assertThatThrownBy(() -> sessionRepository.saveAndFlush(MemberAuthSession.start(memberId,
            RefreshTokenCodec.newSessionId(), RefreshTokenCodec.hash(RefreshTokenCodec.newToken()), T0, ABSOLUTE)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void expiredOrDifferentSessionIsNotCurrent() {
        byte[] sid = RefreshTokenCodec.newSessionId();
        MemberAuthSession session = MemberAuthSession.start(1L, sid,
            RefreshTokenCodec.hash(RefreshTokenCodec.newToken()), T0, ABSOLUTE);

        assertThat(session.isCurrent(sid, ABSOLUTE)).isFalse();                              // 정각 만료
        assertThat(session.isCurrent(RefreshTokenCodec.newSessionId(), T0)).isFalse();      // 다른 sid
    }

    private Long savedMember(String subject) {
        return memberRepository.saveAndFlush(
            Member.newClient("https://accounts.google.com", subject, "s@example.com", T0)).getId();
    }

}
