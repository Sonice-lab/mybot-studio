package com.ragdesk.platform.account.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.entity.Member;
import com.ragdesk.platform.account.entity.Workspace;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class WorkspaceRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-12-04T03:00:00Z");

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Test
    void findsWorkspaceByMemberId() {
        Member member = savedClient("sub-ws-1");
        Workspace saved = workspaceRepository.saveAndFlush(Workspace.createFor(member, T0));

        assertThat(workspaceRepository.findByMemberId(member.getId()))
            .hasValueSatisfying(w -> assertThat(w.getId()).isEqualTo(saved.getId()));
    }

    @Test
    void secondWorkspaceForSameMemberIsRejectedByDatabase() {
        // AC-37의 마지막 방어선: 서비스가 실수해도 DB UNIQUE(member_id)가 막음
        Member member = savedClient("sub-ws-2");
        workspaceRepository.saveAndFlush(Workspace.createFor(member, T0));

        assertThatThrownBy(() -> workspaceRepository.saveAndFlush(Workspace.createFor(member, T0)))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void lockQueryFindsTheWorkspace() {
        Member member = savedClient("sub-ws-3");
        Workspace saved = workspaceRepository.saveAndFlush(Workspace.createFor(member, T0));

        assertThat(workspaceRepository.findByIdForUpdate(saved.getId())).isPresent();
        assertThat(workspaceRepository.findByIdForUpdate(-1L)).isEmpty();
    }

    private Member savedClient(String subject) {
        return memberRepository.saveAndFlush(
            Member.newClient("https://accounts.google.com", subject, "ws@example.com", T0));
    }

}
