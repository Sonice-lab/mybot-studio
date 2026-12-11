package com.ragdesk.platform.support.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.auth.DevLoginFilter;
import com.ragdesk.platform.support.service.WorkEventSignalService;
import com.ragdesk.platform.support.websocket.ChatMessageStompController.RoomEvent;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({
    TestcontainersConfiguration.class,
    WorkChangedBeforeCommitTest.TestJobStatusController.class
})
class WorkChangedRollbackTest {

    private static final String UNDER_REVIEW = "UNDER_REVIEW";
    private static final String REVISION_REQUESTED = "REVISION_REQUESTED";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private WorkEventSignalService workEventSignalService;

    @MockitoSpyBean(name = "brokerMessagingTemplate")
    private SimpMessagingTemplate messagingTemplate;

    private Fixture fixture;

    @BeforeEach
    void setUp() {
        fixture = transactionTemplate.execute(transaction -> {
            String subject = UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO members (issuer, subject, email, name, phone, role, status)
                VALUES (?, ?, ?, ?, ?, 'CLIENT', 'ACTIVE')
                """, "work-changed-rollback-test", subject, subject + "@example.com",
                "테스트 고객", "010-0000-0001");
            long customerId = lastInsertedId();

            jdbc.update("INSERT INTO workspaces (member_id) VALUES (?)", customerId);
            long workspaceId = lastInsertedId();

            jdbc.update("""
                INSERT INTO bots (workspace_id, public_id, lifecycle)
                VALUES (?, ?, 'DRAFT')
                """, workspaceId, UUID.randomUUID().toString());
            long botId = lastInsertedId();

            jdbc.update("""
                INSERT INTO support_rooms
                    (workspace_id, bot_id, type, status, last_activity_at)
                VALUES (?, ?, 'PRODUCTION', 'OPEN', UTC_TIMESTAMP(6))
                """, workspaceId, botId);
            long roomId = lastInsertedId();

            jdbc.update("""
                INSERT INTO production_jobs (room_id, bot_id, kind, status)
                VALUES (?, ?, 'NEW', ?)
                """, roomId, botId, UNDER_REVIEW);
            long jobId = lastInsertedId();

            return new Fixture(customerId, workspaceId, botId, roomId, jobId);
        });
    }

    @AfterEach
    void cleanUp() {
        if (fixture == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(transaction -> {
            jdbc.update("DELETE FROM production_jobs WHERE id = ?", fixture.jobId());
            jdbc.update("DELETE FROM support_rooms WHERE id = ?", fixture.roomId());
            jdbc.update("DELETE FROM bots WHERE id = ?", fixture.botId());
            jdbc.update("DELETE FROM workspaces WHERE id = ?", fixture.workspaceId());
            jdbc.update("DELETE FROM members WHERE id = ?", fixture.customerId());
        });
    }

    @Test
    void doesNotSendWorkChangedAndKeepsPreviousStatusAfterRollback() throws Exception {
        transactionTemplate.executeWithoutResult(transaction -> {
            int updated = jdbc.update(
                "UPDATE production_jobs SET status = ? WHERE id = ?",
                REVISION_REQUESTED, fixture.jobId()
            );
            assertThat(updated).isEqualTo(1);

            workEventSignalService.appendWorkEventSignal(fixture.roomId(), fixture.jobId());

            // 업무 트랜잭션 내부에서 상태 변경 반영 확인
            assertThat(jdbc.queryForObject(
                "SELECT status FROM production_jobs WHERE id = ?",
                String.class, fixture.jobId()
            )).isEqualTo(REVISION_REQUESTED);

            transaction.setRollbackOnly();
        });

        // 롤백 완료 후 상담방 토픽의 이벤트 송신 호출 부재 확인
        verify(messagingTemplate, never()).convertAndSend(
            eq("/topic/rooms/" + fixture.roomId()), any(RoomEvent.class)
        );

        // 별도 REST 요청에서 기존 업무 상태 유지 확인
        mockMvc.perform(get("/__test/work-jobs/{jobId}", fixture.jobId())
                .header(DevLoginFilter.USER_ID_HEADER, Long.toString(fixture.customerId()))
                .header(DevLoginFilter.ROLE_HEADER, "CLIENT"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value(UNDER_REVIEW));
    }

    private long lastInsertedId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private record Fixture(long customerId, long workspaceId, long botId, long roomId, long jobId) {}
}
