package com.ragdesk.platform.statistics.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.statistics.dto.PendingCard;
import com.ragdesk.platform.statistics.dto.PendingCounts;
import com.ragdesk.platform.statistics.dto.PendingDashboardView;
import com.ragdesk.platform.statistics.dto.PendingWorkItem;
import com.ragdesk.platform.statistics.service.AdminDashboardQueryService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AdminDashboardController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class AdminDashboardControllerTest {

    private static final String URL = "/api/v1/admin/dashboard/pending";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccountService accountService;

    @MockitoBean
    private AdminDashboardQueryService queryService;

    @Test
    void adminSeesCountsAndWorkItems() throws Exception {
        given(queryService.getPending()).willReturn(new PendingDashboardView(
            new PendingCounts(3, 2, 1, 0, 1, 2),
            List.of(new PendingWorkItem(PendingCard.MATERIAL_REVIEW, "41", "REVIEWING",
                Instant.parse("2026-12-10T03:00:00Z")))));

        mockMvc.perform(get(URL).header("X-Dev-User-Id", "3").header("X-Dev-Role", "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.counts.newApplication").value(3))
            .andExpect(jsonPath("$.data.counts.refundPending").value(1))
            .andExpect(jsonPath("$.data.counts.unassignedInquiry").value(2))
            .andExpect(jsonPath("$.data.workItems[0].card").value("MATERIAL_REVIEW"))
            .andExpect(jsonPath("$.data.workItems[0].targetId").value("41"))
            .andExpect(jsonPath("$.data.workItems[0].createdAt").value("2026-12-10T03:00:00Z"));
    }

    @Test
    void clientIsForbiddenAndNothingIsRead() throws Exception {
        willThrow(new BusinessException(CommonErrorCode.FORBIDDEN))
            .given(accountService).requireActiveAdmin(any());

        mockMvc.perform(get(URL).header("X-Dev-User-Id", "1").header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verifyNoInteractions(queryService);
    }

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get(URL))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(accountService, queryService);
    }
}
