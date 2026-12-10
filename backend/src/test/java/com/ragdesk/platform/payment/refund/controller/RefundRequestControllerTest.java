package com.ragdesk.platform.payment.refund.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.refund.service.RefundRequestService;

import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.payment.refund.dto.RefundView;
import com.ragdesk.platform.payment.refund.entity.RefundKind;
import com.ragdesk.platform.payment.refund.entity.RefundStatus;
import com.ragdesk.platform.payment.refund.service.RefundReviewService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@WebMvcTest(RefundRequestController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class RefundRequestControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RefundReviewService reviewService;

    @MockitoBean
    private RefundRequestService requestService;

    @Test
    void approveReturns202WithView() throws Exception {
        given(reviewService.approve(any(), anyLong())).willReturn(view(RefundStatus.APPROVED));

        mockMvc.perform(post("/api/v1/refund-requests/9/approve").with(csrf())
                .header("X-Dev-User-Id", "3").header("X-Dev-Role", "ADMIN"))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.data.id").value("9"))
            .andExpect(jsonPath("$.data.status").value("APPROVED"));
    }

    @Test
    void rejectNeedsReason() throws Exception {
        mockMvc.perform(post("/api/v1/refund-requests/9/reject").with(csrf())
                .header("X-Dev-User-Id", "3").header("X-Dev-Role", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" \"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(reviewService);
    }

    @Test
    void getReturnsView() throws Exception {
        given(requestService.get(any(), anyLong())).willReturn(view(RefundStatus.REQUESTED));

        mockMvc.perform(get("/api/v1/refund-requests/9")
                .header("X-Dev-User-Id", "5").header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.id").value("9"));
    }

    @Test
    void cancelReturnsView() throws Exception {
        given(requestService.cancel(any(), anyLong())).willReturn(view(RefundStatus.CANCELED));

        mockMvc.perform(post("/api/v1/refund-requests/9/cancel").with(csrf())
                .header("X-Dev-User-Id", "5").header("X-Dev-Role", "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("CANCELED"));
    }

    @Test
    void listPassesFiltersAndReturnsPage() throws Exception {
        given(requestService.list(any(), isNull(), eq(RefundStatus.REQUESTED), isNull()))
            .willReturn(new CursorPage<>(List.of(view(RefundStatus.REQUESTED)), "next"));

        mockMvc.perform(get("/api/v1/refund-requests").param("status", "REQUESTED")
                .header("X-Dev-User-Id", "3").header("X-Dev-Role", "ADMIN"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].id").value("9"))
            .andExpect(jsonPath("$.data.nextCursor").value("next"));
    }

    @Test
    void unknownStatusIs400() throws Exception {
        mockMvc.perform(get("/api/v1/refund-requests").param("status", "NOPE")
                .header("X-Dev-User-Id", "3").header("X-Dev-Role", "ADMIN"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(requestService);
    }
    private static RefundView view(RefundStatus status) {
        return new RefundView("9", "7", RefundKind.INITIAL, status, "플랫폼 오류",
            Instant.parse("2026-12-10T03:00:00Z"), 0, null, null, false, List.of(), List.of());
    }
}
