package com.ragdesk.platform.notification.controller;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.config.SecurityConfig;
import com.ragdesk.platform.notification.dto.NotificationListView;
import com.ragdesk.platform.notification.dto.NotificationView;
import com.ragdesk.platform.notification.service.NotificationQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// HTTP 입구만 확인: 로그인·CSRF·입력 검증·응답 형식. 업무 규칙은 NotificationQueryServiceTest(실제 DB)에서
@WebMvcTest(NotificationController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class NotificationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotificationQueryService queryService;

    @Test
    void requiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/unread-count"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void listReturnsItemsCursorAndUnreadCountWithStringIds() throws Exception {
        NotificationView view = new NotificationView("9007199254740993", "QUOTE_OFFERED", "견적이 도착했습니다.",
                "QUOTE", "15", Instant.parse("2026-12-08T03:00:00Z"), null);
        given(queryService.list(any(), eq("abc"), eq(10)))
                .willReturn(new NotificationListView(List.of(view), "next", 3));

        mockMvc.perform(get("/api/v1/notifications").param("cursor", "abc").param("limit", "10")
                        .header("X-Dev-User-Id", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.items[0].message").value("견적이 도착했습니다."))
                .andExpect(jsonPath("$.data.items[0].resourceType").value("QUOTE"))
                .andExpect(jsonPath("$.data.items[0].resourceId").value("15"))
                .andExpect(jsonPath("$.data.items[0].title").doesNotExist())
                .andExpect(jsonPath("$.data.nextCursor").value("next"))
                .andExpect(jsonPath("$.data.unreadCount").value(3));
    }

    @Test
    void unreadCountReturnsCount() throws Exception {
        given(queryService.unreadCount(any())).willReturn(5L);

        mockMvc.perform(get("/api/v1/notifications/unread-count").header("X-Dev-User-Id", "8")
                        .header("X-Dev-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(5));
        verify(queryService).unreadCount(new LoginUser(8L, Role.ADMIN));
    }

    @Test
    void acknowledgeWithoutCsrfIsForbidden() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/acknowledge").header("X-Dev-User-Id", "7")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"1\"]}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(queryService);
    }

    @Test
    void acknowledgeReturns204AndPassesDistinctLongIds() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/acknowledge").with(csrf()).header("X-Dev-User-Id", "7")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"3\",\"1\",\"3\"]}"))
                .andExpect(status().isNoContent());
        verify(queryService).acknowledge(new LoginUser(7L, Role.CLIENT), List.of(3L, 1L));
    }

    @Test
    void acknowledgeRejectsBadIds() throws Exception {
        for (String body : List.of("{}", "{\"ids\":[\"abc\"]}", "{\"ids\":[\"0\"]}", "{\"ids\":[null]}",
                "{\"ids\":[\"99999999999999999999\"]}")) {
            mockMvc.perform(post("/api/v1/notifications/acknowledge").with(csrf()).header("X-Dev-User-Id", "7")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        verifyNoInteractions(queryService);
    }

    @Test
    void acknowledgeRejectsMoreThan100Ids() throws Exception {
        String ids = String.join(",", java.util.stream.IntStream.rangeClosed(1, 101)
                .mapToObj(i -> "\"" + i + "\"").toList());
        mockMvc.perform(post("/api/v1/notifications/acknowledge").with(csrf()).header("X-Dev-User-Id", "7")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[" + ids + "]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(queryService);
    }
}
