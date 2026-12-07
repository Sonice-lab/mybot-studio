package com.ragdesk.platform.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.repository.BotRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;

// chatbot 계약(#48)이 실제 MySQL에서 상태를 맞게 바꾸는지 확인. Docker 필요
// @Transactional: 테스트마다 끝나면 롤백되어 서로 데이터가 섞이지 않음
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class ChatbotServiceImplTest {

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private BotRepository botRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    private Long workspaceId;

    // bots.workspace_id가 workspaces FK라서 회원·워크스페이스를 먼저 넣음 (account 엔티티는 #26 담당이라 SQL로)
    @BeforeEach
    void setUp() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        workspaceId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    // 1차 캐시를 비우고 DB에서 다시 읽어, 실제로 저장됐는지 확인
    private Bot reload(Long botId) {
        entityManager.flush();
        entityManager.clear();
        return botRepository.findById(botId).orElseThrow();
    }

    @Test
    void 후보_챗봇은_PROVISIONING이고_공개ID가_서로_다르다() {
        Bot first = reload(chatbotService.createCandidateBot(workspaceId));
        Bot second = reload(chatbotService.createCandidateBot(workspaceId));

        assertThat(first.getLifecycle()).isEqualTo(BotLifecycle.PROVISIONING);
        assertThat(first.isManualEnabled()).isFalse();
        assertThat(first.isRefundBlock()).isFalse();
        assertThat(first.getWorkspaceId()).isEqualTo(workspaceId);
        assertThat(first.getPublicId()).isNotEqualTo(second.getPublicId());
    }

    // 활성 지식·설정 ID는 NULL 허용 FK라, 상태 전이만 보는 여기서는 null로 둠 (#42·#46 연결 후 실제 ID로)
    @Test
    void 최초_승인하면_ISSUED가_되고_수동_활성이_켜진다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);

        chatbotService.activateVersion(botId, null, null);

        Bot bot = reload(botId);
        assertThat(bot.getLifecycle()).isEqualTo(BotLifecycle.ISSUED);
        assertThat(bot.isManualEnabled()).isTrue();
        assertThat(bot.isServiceAvailable()).isTrue();
    }

    @Test
    void 이미_승인된_챗봇을_다시_승인하면_INVALID_STATE() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);

        assertThatThrownBy(() -> chatbotService.activateVersion(botId, null, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 환불_차단_중에는_켤_수_없고_운영_불가가_유지된다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);
        chatbotService.setRefundBlock(botId, true);

        Bot bot = reload(botId);
        assertThat(bot.isServiceAvailable()).isFalse();
        assertThatThrownBy(() -> bot.changeManualEnabled(true))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(ChatbotErrorCode.REFUND_BLOCKED);
    }

    @Test
    void 환불_완료하면_REVOKED가_되고_승인_전_챗봇은_종료할_수_없다() {
        Long issuedId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(issuedId, null, null);
        Long candidateId = chatbotService.createCandidateBot(workspaceId);

        chatbotService.revoke(issuedId);

        assertThat(reload(issuedId).getLifecycle()).isEqualTo(BotLifecycle.REVOKED);
        assertThatThrownBy(() -> chatbotService.revoke(candidateId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 없는_챗봇이면_RESOURCE_NOT_FOUND() {
        assertThatThrownBy(() -> chatbotService.revoke(Long.MAX_VALUE))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 트랜잭션_안에서_챗봇을_잠글_수_있다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);

        assertThatCode(() -> chatbotService.lockBot(botId)).doesNotThrowAnyException();
    }

    @Test
    void 없는_챗봇을_잠그면_RESOURCE_NOT_FOUND() {
        assertThatThrownBy(() -> chatbotService.lockBot(Long.MAX_VALUE))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // 클래스의 @Transactional을 여기서 끝내(롤백) 호출자 트랜잭션이 없는 상황을 만듦
    @Test
    void 트랜잭션_없이_잠그면_IllegalTransactionStateException() {
        TestTransaction.end();

        assertThatThrownBy(() -> chatbotService.lockBot(Long.MAX_VALUE))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
