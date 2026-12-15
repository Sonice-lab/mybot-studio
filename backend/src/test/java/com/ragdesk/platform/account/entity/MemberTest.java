package com.ragdesk.platform.account.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.ragdesk.platform.global.auth.Role;
import org.junit.jupiter.api.Test;

class MemberTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    @Test
    void newClientStartsWithProfileRequired() {
        Member member = Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0);

        assertThat(member.getRole()).isEqualTo(Role.CLIENT);
        assertThat(member.getStatus()).isEqualTo(MemberStatus.PROFILE_REQUIRED);
        assertThat(member.getCreatedAt()).isEqualTo(T0);
        assertThat(member.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void completeProfileMakesActive() {
        Member member = Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0);

        member.completeProfile("b@example.com", "홍길동", "010-0000-0000", T1);

        assertThat(member.getStatus()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(member.getEmail()).isEqualTo("b@example.com");
        assertThat(member.getUpdatedAt()).isEqualTo(T1);
        assertThat(member.getCreatedAt()).isEqualTo(T0); // 생성 시각은 그대로
    }

    @Test
    void completeProfileTwiceIsRefused() {
        Member member = Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0);
        member.completeProfile("b@example.com", "홍길동", "010-0000-0000", T1);

        assertThatThrownBy(() -> member.completeProfile("c@example.com", "다른이름", "010-1111-1111", T1))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onlyActiveOrWithdrawalRequestedCanUseService() {
        assertThat(MemberStatus.ACTIVE.canUseService()).isTrue();
        assertThat(MemberStatus.WITHDRAWAL_REQUESTED.canUseService()).isTrue();
        assertThat(MemberStatus.PROFILE_REQUIRED.canUseService()).isFalse();
        assertThat(MemberStatus.DISABLED.canUseService()).isFalse();
        assertThat(MemberStatus.WITHDRAWN.canUseService()).isFalse();
    }

    @Test
    void updateProfileChangesOnlyGivenFields() {
        Member member = Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0);
        member.completeProfile("b@example.com", "홍길동", "010-0000-0000", T0);

        member.updateProfile(null, "김철수", null, T1);

        assertThat(member.getName()).isEqualTo("김철수");
        assertThat(member.getEmail()).isEqualTo("b@example.com"); // 안 보낸 칸은 그대로
        assertThat(member.getPhone()).isEqualTo("010-0000-0000");
        assertThat(member.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void updateProfileBeforeCompletingIsRefused() {
        Member member = Member.newClient("https://accounts.google.com", "sub-1", "a@example.com", T0);

        assertThatThrownBy(() -> member.updateProfile(null, "김철수", null, T1))
            .isInstanceOf(IllegalStateException.class);
    }
}
