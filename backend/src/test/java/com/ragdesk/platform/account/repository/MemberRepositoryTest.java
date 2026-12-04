package com.ragdesk.platform.account.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.MemberStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 실제 MySQL(Testcontainers) + Flyway 테이블에서 매핑 확인. 테스트마다 롤백되어 데이터가 남지 않음
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class MemberRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");

    @Autowired
    private MemberRepository memberRepository;

    @Test
    void savesAndFindsByIssuerAndSubject() {
        memberRepository.saveAndFlush(Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0));

        Member found = memberRepository.findByIssuerAndSubject("https://accounts.google.com", "sub-1").orElseThrow();

        assertThat(found.getId()).isNotNull();
        assertThat(found.getStatus()).isEqualTo(MemberStatus.PROFILE_REQUIRED);
        assertThat(found.getCreatedAt()).isEqualTo(T0);
    }

    @Test
    void subjectIsCaseSensitive() {
        // utf8mb4_bin: 대소문자가 다르면 다른 계정 (구글 subject를 정확히 비교)
        memberRepository.saveAndFlush(Member.newClient("https://accounts.google.com", "Sub-1", "a@example.com", T0));

        assertThat(memberRepository.findByIssuerAndSubject("https://accounts.google.com", "sub-1")).isEmpty();
    }

    @Test
    void sameIssuerAndSubjectCannotBeSavedTwice() {
        memberRepository.saveAndFlush(Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0));

        assertThatThrownBy(() -> memberRepository.saveAndFlush(
            Member.newClient("https://accounts.google.com", "sub-1", "b@example.com", T0)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

}
