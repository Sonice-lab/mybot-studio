package com.ragdesk.platform.application.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.account.service.MemberProfile;
import com.ragdesk.platform.application.entity.ProductionJob;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.Role;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JobNotificationLabelerTest {

    private static final Long JOB_ID = 51L;
    private static final Long BOT_ID = 31L;
    private static final Long WORKSPACE_ID = 21L;
    private static final Long OWNER_ID = 11L;

    @Mock private ProductionJobRepository productionJobRepository;
    @Mock private ChatbotService chatbotService;
    @Mock private AccountService accountService;

    @InjectMocks private JobNotificationLabeler labeler;

    @Test
    void 고객_이름과_제작_번호를_표시한다() {
        stubOwner(new MemberProfile("홍길동", Role.CLIENT));

        assertThat(labeler.label(JOB_ID, BOT_ID)).isEqualTo("홍길동 · 제작 #51");
    }

    @Test
    void 이름이_없는_고객은_고객으로_표시한다() {
        stubOwner(new MemberProfile(null, Role.CLIENT));

        assertThat(labeler.label(JOB_ID, BOT_ID)).isEqualTo("고객 · 제작 #51");
    }

    @Test
    void 프로필을_찾을_수_없어도_제작_번호는_표시한다() {
        when(chatbotService.findWorkspaceId(BOT_ID)).thenReturn(WORKSPACE_ID);
        when(accountService.requireWorkspaceOwnerId(WORKSPACE_ID)).thenReturn(OWNER_ID);
        when(accountService.findMemberProfiles(anyCollection())).thenReturn(Map.of());

        assertThat(labeler.label(JOB_ID, BOT_ID)).isEqualTo("고객 · 제작 #51");
    }

    @Test
    void 작업_번호만_알면_작업에서_챗봇을_찾아_표시한다() {
        ProductionJob job = ProductionJob.createInitial(BOT_ID, 41L);
        ReflectionTestUtils.setField(job, "id", JOB_ID);
        when(productionJobRepository.findById(JOB_ID)).thenReturn(Optional.of(job));
        stubOwner(new MemberProfile("홍길동", Role.CLIENT));

        assertThat(labeler.label(JOB_ID)).isEqualTo("홍길동 · 제작 #51");
    }

    @Test
    void 작업이_없으면_제작_번호만_표시한다() {
        when(productionJobRepository.findById(JOB_ID)).thenReturn(Optional.empty());

        assertThat(labeler.label(JOB_ID)).isEqualTo("제작 #51");
    }

    private void stubOwner(MemberProfile profile) {
        when(chatbotService.findWorkspaceId(BOT_ID)).thenReturn(WORKSPACE_ID);
        when(accountService.requireWorkspaceOwnerId(WORKSPACE_ID)).thenReturn(OWNER_ID);
        when(accountService.findMemberProfiles(anyCollection()))
            .thenReturn(Map.<Long, MemberProfile>of(OWNER_ID, profile));
    }
}
