package com.ragdesk.platform.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.PublicSettings;
import com.ragdesk.platform.chatbot.dto.QuestionSnapshot;
import com.ragdesk.platform.chatbot.widget.WidgetErrorCode;
import com.ragdesk.platform.chatbot.dto.WidgetBotView;
import com.ragdesk.platform.chatbot.entity.Bot;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.entity.BotOrigin;
import com.ragdesk.platform.chatbot.entity.BotSetting;
import com.ragdesk.platform.chatbot.repository.BotOriginRepository;
import com.ragdesk.platform.chatbot.repository.BotRepository;
import com.ragdesk.platform.chatbot.repository.BotSettingRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.EntityManager;
import java.time.Instant;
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
    private BotOriginRepository botOriginRepository;

    @Autowired
    private BotSettingRepository botSettingRepository;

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
    void 환불_완료하면_운영_중이든_승인_전이든_REVOKED가_된다() {
        Long issuedId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(issuedId, null, null);
        Long candidateId = chatbotService.createCandidateBot(workspaceId);

        chatbotService.revoke(issuedId);
        chatbotService.revoke(candidateId); // 제작 불가 환불 완료 (#69)

        assertThat(reload(issuedId).getLifecycle()).isEqualTo(BotLifecycle.REVOKED);
        assertThat(reload(candidateId).getLifecycle()).isEqualTo(BotLifecycle.REVOKED);
    }

    @Test
    void 챗봇의_워크스페이스_ID를_돌려주고_없으면_RESOURCE_NOT_FOUND() {
        Long botId = chatbotService.createCandidateBot(workspaceId);

        assertThat(chatbotService.findWorkspaceId(botId)).isEqualTo(workspaceId);
        assertThatThrownBy(() -> chatbotService.findWorkspaceId(Long.MAX_VALUE))
            .extracting(e -> ((BusinessException) e).errorCode())
            .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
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

    @Test
    void 탈퇴하면_승인_전과_운영_중_챗봇은_WITHDRAWN이_되고_이미_종료된_챗봇은_그대로다() {
        Long candidateId = chatbotService.createCandidateBot(workspaceId);
        Long issuedId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(issuedId, null, null);
        Long revokedId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(revokedId, null, null);
        chatbotService.revoke(revokedId);

        chatbotService.deactivateAllForWithdrawal(workspaceId);

        assertThat(reload(candidateId).getLifecycle()).isEqualTo(BotLifecycle.WITHDRAWN);
        assertThat(reload(issuedId).getLifecycle()).isEqualTo(BotLifecycle.WITHDRAWN);
        assertThat(reload(revokedId).getLifecycle()).isEqualTo(BotLifecycle.REVOKED);
    }

    @Test
    void 탈퇴한_챗봇은_위젯에서_서비스_불가가_되고_질문도_BOT_UNAVAILABLE이다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);
        String publicId = reload(botId).getPublicId();

        chatbotService.deactivateAllForWithdrawal(workspaceId);

        assertThat(chatbotService.findWidgetBot(publicId).serviceAvailable()).isFalse();
        assertThatThrownBy(() -> chatbotService.snapshotForQuestion(botId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(WidgetErrorCode.BOT_UNAVAILABLE));
    }

    @Test
    void 탈퇴해도_다른_워크스페이스의_챗봇은_그대로다() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "other@example.com");
        Long otherMemberId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", otherMemberId);
        Long otherWorkspaceId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Long otherBotId = chatbotService.createCandidateBot(otherWorkspaceId);
        chatbotService.activateVersion(otherBotId, null, null);

        chatbotService.deactivateAllForWithdrawal(workspaceId);

        assertThat(reload(otherBotId).getLifecycle()).isEqualTo(BotLifecycle.ISSUED);
    }

    @Test
    void 탈퇴_처리는_두_번_불러도_안전하고_챗봇이_없어도_안전하다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);

        chatbotService.deactivateAllForWithdrawal(workspaceId);

        assertThatCode(() -> chatbotService.deactivateAllForWithdrawal(workspaceId)).doesNotThrowAnyException();
        assertThatCode(() -> chatbotService.deactivateAllForWithdrawal(Long.MAX_VALUE)).doesNotThrowAnyException();
        assertThat(reload(botId).getLifecycle()).isEqualTo(BotLifecycle.WITHDRAWN);
    }

    @Test
    void 탈퇴한_챗봇은_다시_승인하거나_켜거나_종료하거나_환불_제한을_바꿀_수_없다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);
        chatbotService.deactivateAllForWithdrawal(workspaceId);
        Bot withdrawn = reload(botId);

        assertThatThrownBy(() -> chatbotService.activateVersion(botId, null, null))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
        assertThatThrownBy(() -> withdrawn.changeManualEnabled(true))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
        assertThatThrownBy(() -> chatbotService.revoke(botId))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
        assertThatThrownBy(() -> chatbotService.setRefundBlock(botId, true))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 탈퇴_처리는_트랜잭션_없이_부르면_IllegalTransactionStateException() {
        TestTransaction.end();

        assertThatThrownBy(() -> chatbotService.deactivateAllForWithdrawal(Long.MAX_VALUE))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void 내_워크스페이스_챗봇이면_소유권_확인을_통과한다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);

        assertThatCode(() -> chatbotService.requireOwnedBot(botId, workspaceId)).doesNotThrowAnyException();
    }

    @Test
    void 다른_워크스페이스_챗봇이면_RESOURCE_NOT_FOUND() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "other@example.com");
        Long otherMemberId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", otherMemberId);
        Long otherWorkspaceId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        assertThatThrownBy(() -> chatbotService.requireOwnedBot(botId, otherWorkspaceId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 없는_챗봇의_소유권을_확인하면_RESOURCE_NOT_FOUND() {
        assertThatThrownBy(() -> chatbotService.requireOwnedBot(Long.MAX_VALUE, workspaceId))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 없는_공개ID로_위젯_조회하면_RESOURCE_NOT_FOUND() {
        assertThatThrownBy(() -> chatbotService.findWidgetBot("no-such-public-id"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // 승인 전이어도 예외 없이 운영 불가·설정 없음으로 돌려줘야 위젯 쪽이 409/404를 직접 고를 수 있음
    @Test
    void 승인_전_챗봇은_운영_불가이고_공개_설정이_없다() {
        Bot bot = reload(chatbotService.createCandidateBot(workspaceId));

        WidgetBotView view = chatbotService.findWidgetBot(bot.getPublicId());

        assertThat(view.botId()).isEqualTo(bot.getId());
        assertThat(view.serviceAvailable()).isFalse();
        assertThat(view.publicSettings()).isNull();
        assertThat(view.allowedOrigins()).isEmpty();
    }

    @Test
    void 위젯_조회에_허용_도메인_목록이_담긴다() {
        Bot bot = reload(chatbotService.createCandidateBot(workspaceId));
        botOriginRepository.save(new BotOrigin(bot.getId(), "https://shop.com:443", Instant.now()));
        botOriginRepository.save(new BotOrigin(bot.getId(), "http://localhost:3000", Instant.now()));

        WidgetBotView view = chatbotService.findWidgetBot(bot.getPublicId());

        assertThat(view.allowedOrigins())
                .containsExactlyInAnyOrder("https://shop.com:443", "http://localhost:3000");
    }

    @Test
    void 승인된_챗봇은_운영_가능이고_활성_설정을_공개_설정으로_준다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        BotSetting setting = botSettingRepository.save(new BotSetting(
                botId, "상담봇", "테스트 쇼핑몰", null, "https://shop.com/contact",
                "안녕하세요", "#3366FF", 1, "{}", Instant.now()));
        chatbotService.activateVersion(botId, null, setting.getId());

        WidgetBotView view = chatbotService.findWidgetBot(reload(botId).getPublicId());

        assertThat(view.serviceAvailable()).isTrue();
        assertThat(view.publicSettings()).isEqualTo(new PublicSettings(
                "상담봇", "테스트 쇼핑몰", "안녕하세요", "#3366FF", null, "https://shop.com/contact"));
    }

    // 방문자 질문 스냅숏 (#49) ---------------------------------------------------------------

    @Test
    void 운영_중인_챗봇은_활성_지식_설정과_문의처를_준다() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        BotSetting setting = saveSetting(botId);
        Long versionId = insertVersion(botId);
        chatbotService.activateVersion(botId, versionId, setting.getId());

        chatbotService.lockBot(botId);
        QuestionSnapshot snapshot = chatbotService.snapshotForQuestion(botId);

        assertThat(snapshot).isEqualTo(new QuestionSnapshot(versionId, setting.getId(), null, "https://shop.com/contact"));
    }

    @Test
    void 승인_전이면_BOT_UNAVAILABLE() {
        Long botId = chatbotService.createCandidateBot(workspaceId);

        assertThatThrownBy(() -> chatbotService.snapshotForQuestion(botId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(WidgetErrorCode.BOT_UNAVAILABLE));
    }

    @Test
    void 환불_제한_중이면_BOT_UNAVAILABLE() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        BotSetting setting = saveSetting(botId);
        chatbotService.activateVersion(botId, insertVersion(botId), setting.getId());
        chatbotService.setRefundBlock(botId, true);

        assertThatThrownBy(() -> chatbotService.snapshotForQuestion(botId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(WidgetErrorCode.BOT_UNAVAILABLE));
    }

    @Test
    void 활성_지식이_없으면_BOT_UNAVAILABLE() {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, saveSetting(botId).getId());

        assertThatThrownBy(() -> chatbotService.snapshotForQuestion(botId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(WidgetErrorCode.BOT_UNAVAILABLE));
    }

    @Test
    void 스냅숏은_트랜잭션_밖에서_부르면_예외() {
        TestTransaction.end(); // 이 테스트만 트랜잭션 없이

        assertThatThrownBy(() -> chatbotService.snapshotForQuestion(Long.MAX_VALUE))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private BotSetting saveSetting(Long botId) {
        return botSettingRepository.save(new BotSetting(
                botId, "상담봇", "테스트 쇼핑몰", null, "https://shop.com/contact",
                "안녕하세요", "#3366FF", 1, "{}", Instant.now()));
    }

    // bots.active_version_id가 knowledge_versions FK라서 상담방 → 작업 → 제출본 → 버전을 SQL로 만듦 (다른 모듈 엔티티라서)
    private Long insertVersion(Long botId) {
        jdbcTemplate.update("INSERT INTO support_rooms (workspace_id, bot_id, type, status, last_activity_at) VALUES (?, ?, 'PRODUCTION', 'OPEN', NOW(6))",
                workspaceId, botId);
        jdbcTemplate.update("INSERT INTO production_jobs (room_id, bot_id, kind, status) VALUES (LAST_INSERT_ID(), ?, 'INITIAL', 'INSPECTION')", botId);
        Long jobId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Long memberId = jdbcTemplate.queryForObject("SELECT member_id FROM workspaces WHERE id = ?", Long.class, workspaceId);
        jdbcTemplate.update("""
                INSERT INTO submissions (job_id, version, object_key, filename, size_bytes, page_count,
                                         sha256, site_name, contact_text, submitted_by)
                VALUES (?, 1, ?, 'guide.pdf', 1000, 10, ?, '테스트 상점', '010-0000-0000', ?)
                """, jobId, UUID.randomUUID().toString(), new byte[32], memberId);
        jdbcTemplate.update("""
                INSERT INTO knowledge_versions (bot_id, submission_id, version, status, embedding_model, dimension, chunk_config)
                VALUES (?, LAST_INSERT_ID(), 1, 'READY', 'test-model', 4, '{}')
                """, botId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
