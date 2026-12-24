package com.ragdesk.platform.chatbot.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.ChatbotErrorCode;
import com.ragdesk.platform.chatbot.dto.ActivationRequest;
import com.ragdesk.platform.chatbot.dto.BotSettingsRequest;
import com.ragdesk.platform.chatbot.dto.BotView;
import com.ragdesk.platform.chatbot.dto.InstallationView;
import com.ragdesk.platform.chatbot.dto.OriginRequest;
import com.ragdesk.platform.chatbot.dto.OriginView;
import com.ragdesk.platform.chatbot.entity.BotLifecycle;
import com.ragdesk.platform.chatbot.entity.BotSetting;
import com.ragdesk.platform.chatbot.repository.BotRepository;
import com.ragdesk.platform.chatbot.repository.BotSettingRepository;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

// 고객용 챗봇 관리 API의 업무 규칙 (#48 API-06-01~07). 실제 MySQL 사용, Docker 필요
// @Transactional: 테스트마다 롤백되어 데이터가 섞이지 않음
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class BotManagementServiceTest {

    @Autowired
    private BotManagementService botManagementService;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private BotRepository botRepository;

    @Autowired
    private BotSettingRepository botSettingRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    private Long myWorkspaceId;
    private Long otherWorkspaceId;

    @BeforeEach
    void setUp() {
        myWorkspaceId = createWorkspace();
        otherWorkspaceId = createWorkspace();
    }

    // bots.workspace_id가 FK라 회원·워크스페이스를 먼저 넣음 (account 엔티티는 #26 담당이라 SQL로)
    private Long createWorkspace() {
        jdbcTemplate.update(
                "INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, ?, 'CLIENT', 'ACTIVE')",
                "https://accounts.google.com", UUID.randomUUID().toString(), "test@example.com");
        Long memberId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    // 승인된 챗봇 (활성 지식·설정 ID는 NULL 허용 FK라 상태만 보는 여기서는 null)
    private Long issuedBot(Long workspaceId) {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        chatbotService.activateVersion(botId, null, null);
        return botId;
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static void assertError(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode())
                .isEqualTo(expected);
    }

    // --- API-06-01·02 목록·상세 ---

    @Test
    void 목록에는_내_승인된_챗봇만_나온다() {
        Long issued = issuedBot(myWorkspaceId);
        chatbotService.createCandidateBot(myWorkspaceId);   // 후보 — 안 보여야 함
        issuedBot(otherWorkspaceId);                         // 남의 것 — 안 보여야 함

        assertThat(botManagementService.list(myWorkspaceId))
                .extracting(BotView::id)
                .containsExactly(String.valueOf(issued));
    }

    // 환불해도 DB 행은 남고 상태만 REVOKED로 바뀜 (#359)
    @Test
    void 환불로_종료된_챗봇은_운영_중인_챗봇_뒤에_이름과_함께_나온다() {
        Long issued = issuedBot(myWorkspaceId);
        Long ended = issuedBotWithSetting(myWorkspaceId);   // 더 늦게 만들었지만 종료됐으므로 뒤로
        chatbotService.revoke(ended);
        flushAndClear();

        assertThat(botRepository.findById(ended)).isPresent();
        assertThat(botManagementService.list(myWorkspaceId))
                .extracting(BotView::id, BotView::lifecycle, BotView::botName, BotView::serviceAvailable)
                .containsExactly(
                        tuple(String.valueOf(issued), BotLifecycle.ISSUED, null, true),
                        tuple(String.valueOf(ended), BotLifecycle.REVOKED, "상담봇", false));
        // 목록에만 나옴: 상세·설치 코드는 전과 같이 막힘
        assertError(() -> botManagementService.findById(ended, myWorkspaceId), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> botManagementService.getInstallation(ended, myWorkspaceId), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 완성된_적_없이_환불됐거나_탈퇴로_끝났거나_남의_종료된_챗봇은_목록에_없다() {
        chatbotService.revoke(chatbotService.createCandidateBot(myWorkspaceId));   // 제작 불가 환불
        chatbotService.revoke(issuedBotWithSetting(otherWorkspaceId));                   // 남의 것
        issuedBotWithSetting(myWorkspaceId);
        chatbotService.deactivateAllForWithdrawal(myWorkspaceId);                  // 회원 탈퇴
        flushAndClear();

        assertThat(botManagementService.list(myWorkspaceId)).isEmpty();
    }

    @Test
    void 상세는_남의_챗봇과_후보를_404로_숨긴다() {
        Long mine = issuedBot(myWorkspaceId);
        Long candidate = chatbotService.createCandidateBot(myWorkspaceId);
        Long others = issuedBot(otherWorkspaceId);

        BotView view = botManagementService.findById(mine, myWorkspaceId);
        assertThat(view.id()).isEqualTo(String.valueOf(mine));
        assertThat(view.manualActive()).isTrue();
        assertThat(view.serviceAvailable()).isTrue();

        assertError(() -> botManagementService.findById(others, myWorkspaceId), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> botManagementService.findById(candidate, myWorkspaceId), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> botManagementService.findById(Long.MAX_VALUE, myWorkspaceId), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // --- API-06-03 설치 코드 ---

    @Test
    void 설치_코드는_승인_후에만_나오고_공개ID와_도메인을_담는다() {
        Long botId = issuedBot(myWorkspaceId);
        botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("https://shop.com"));

        InstallationView view = botManagementService.getInstallation(botId, myWorkspaceId);
        String publicId = botRepository.findById(botId).orElseThrow().getPublicId();

        assertThat(view.publicId()).isEqualTo(publicId);
        // loader.js가 읽는 주소·속성 이름 그대로 (테스트는 application.yml의 로컬 주소)
        assertThat(view.scriptCode()).isEqualTo(
                "<script src=\"http://localhost:8080/widget/loader.js\" data-public-id=\"" + publicId + "\" async></script>");
        assertThat(view.origins()).containsExactly("https://shop.com:443");
    }

    @Test
    void 승인_전_설치_코드는_409() {
        Long candidate = chatbotService.createCandidateBot(myWorkspaceId);

        assertError(() -> botManagementService.getInstallation(candidate, myWorkspaceId), CommonErrorCode.INVALID_STATE);
    }

    // --- API-06-04·05·06 허용 도메인 ---

    @Test
    void 도메인은_정규화해서_저장하고_목록에서_보인다() {
        Long botId = issuedBot(myWorkspaceId);

        OriginView added = botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("HTTPS://Shop.com"));
        flushAndClear();

        assertThat(added.origin()).isEqualTo("https://shop.com:443");
        assertThat(botManagementService.getOrigins(botId, myWorkspaceId))
                .extracting(OriginView::origin)
                .containsExactly("https://shop.com:443");
    }

    @Test
    void 같은_사이트를_다른_모양으로_다시_등록하면_409() {
        Long botId = issuedBot(myWorkspaceId);
        botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("https://shop.com"));

        assertError(() -> botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("https://shop.com:443")),
                CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 와일드카드_도메인은_400_INVALID_ORIGIN() {
        Long botId = issuedBot(myWorkspaceId);

        assertError(() -> botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("*.shop.com")),
                ChatbotErrorCode.INVALID_ORIGIN);
    }

    @Test
    void 남의_챗봇_도메인은_보거나_추가할_수_없다() {
        Long others = issuedBot(otherWorkspaceId);

        assertError(() -> botManagementService.getOrigins(others, myWorkspaceId), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertError(() -> botManagementService.addOrigin(others, myWorkspaceId, new OriginRequest("https://shop.com")),
                CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 도메인_삭제_후_목록에서_사라진다() {
        Long botId = issuedBot(myWorkspaceId);
        OriginView added = botManagementService.addOrigin(botId, myWorkspaceId, new OriginRequest("https://shop.com"));

        botManagementService.deleteOrigin(botId, myWorkspaceId, Long.valueOf(added.id()));
        flushAndClear();

        assertThat(botManagementService.getOrigins(botId, myWorkspaceId)).isEmpty();
    }

    @Test
    void 다른_챗봇의_도메인_번호로_삭제하면_404() {
        Long myBot = issuedBot(myWorkspaceId);
        Long myOtherBot = issuedBot(myWorkspaceId);
        OriginView otherBotsOrigin = botManagementService.addOrigin(myOtherBot, myWorkspaceId, new OriginRequest("https://shop.com"));

        assertError(() -> botManagementService.deleteOrigin(myBot, myWorkspaceId, Long.valueOf(otherBotsOrigin.id())),
                CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    // --- API-06-07 켜기·끄기 ---

    @Test
    void 끄고_켜면_DB에_반영된다() {
        Long botId = issuedBot(myWorkspaceId);

        botManagementService.changeActivation(botId, myWorkspaceId, new ActivationRequest(false));
        flushAndClear();
        assertThat(botRepository.findById(botId).orElseThrow().isManualEnabled()).isFalse();

        BotView view = botManagementService.changeActivation(botId, myWorkspaceId, new ActivationRequest(true));
        flushAndClear();
        assertThat(view.manualActive()).isTrue();
        assertThat(botRepository.findById(botId).orElseThrow().isManualEnabled()).isTrue();
    }

    @Test
    void 환불_차단_중에는_켤_수_없고_끄기는_된다() {
        Long botId = issuedBot(myWorkspaceId);
        chatbotService.setRefundBlock(botId, true);

        assertError(() -> botManagementService.changeActivation(botId, myWorkspaceId, new ActivationRequest(true)),
                ChatbotErrorCode.REFUND_BLOCKED);

        BotView view = botManagementService.changeActivation(botId, myWorkspaceId, new ActivationRequest(false));
        assertThat(view.manualActive()).isFalse();
        assertThat(view.serviceAvailable()).isFalse();
    }

    @Test
    void 승인_전_챗봇은_켤_수_없다() {
        Long candidate = chatbotService.createCandidateBot(myWorkspaceId);

        assertError(() -> botManagementService.changeActivation(candidate, myWorkspaceId, new ActivationRequest(true)),
                CommonErrorCode.INVALID_STATE);
    }

    // --- API-06-08 표시 설정 수정 (#83) ---

    // 활성 설정(revision 1)이 있는 승인된 챗봇
    private Long issuedBotWithSetting(Long workspaceId) {
        Long botId = chatbotService.createCandidateBot(workspaceId);
        BotSetting setting = botSettingRepository.save(new BotSetting(
                botId, "상담봇", "테스트 쇼핑몰", "고객센터 1588-0000", "https://shop.com/contact",
                "안녕하세요", "#3366FF", 1, "{}", Instant.now()));
        chatbotService.activateVersion(botId, null, setting.getId());
        return botId;
    }

    private static BotSettingsRequest only(String siteName, String contactText, String contactUrl,
                                           String botName, String color, String welcome) {
        return new BotSettingsRequest(siteName, contactText, contactUrl, botName, color, welcome);
    }

    private int settingCount(Long botId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM bot_settings WHERE bot_id = ?", Integer.class, botId);
    }

    @Test
    void 상세에_표시_설정의_현재_값이_담긴다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        BotView view = botManagementService.findById(botId, myWorkspaceId);

        assertThat(view.welcome()).isEqualTo("안녕하세요");
        assertThat(view.color()).isEqualTo("#3366FF");
        assertThat(view.contactText()).isEqualTo("고객센터 1588-0000");
        assertThat(view.contactUrl()).isEqualTo("https://shop.com/contact");
    }

    @Test
    void 설정을_고치면_새_revision이_활성이_되고_이전_설정은_남는다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);
        Long oldSettingId = botRepository.findById(botId).orElseThrow().getActiveSettingId();

        BotView view = botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, null, "새 이름", "#112233", "새 환영 문구"));
        flushAndClear();

        assertThat(view.botName()).isEqualTo("새 이름");
        assertThat(view.color()).isEqualTo("#112233");
        assertThat(view.welcome()).isEqualTo("새 환영 문구");
        Long newSettingId = botRepository.findById(botId).orElseThrow().getActiveSettingId();
        assertThat(newSettingId).isNotEqualTo(oldSettingId);
        // 이전 설정은 그대로 남아 진행 중인 질문·테스트가 계속 가리킬 수 있다
        assertThat(botSettingRepository.findById(oldSettingId).orElseThrow().getBotName()).isEqualTo("상담봇");
        assertThat(botSettingRepository.findById(newSettingId).orElseThrow().getRevision()).isEqualTo(2);
        assertThat(settingCount(botId)).isEqualTo(2);
    }

    @Test
    void 보내지_않은_항목은_그대로_이어진다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        BotView view = botManagementService.updateSettings(botId, myWorkspaceId,
                only("새 사이트", null, null, null, null, null));

        assertThat(view.siteName()).isEqualTo("새 사이트");
        assertThat(view.botName()).isEqualTo("상담봇");
        assertThat(view.color()).isEqualTo("#3366FF");
        assertThat(view.contactText()).isEqualTo("고객센터 1588-0000");
        assertThat(view.contactUrl()).isEqualTo("https://shop.com/contact");
    }

    @Test
    void 값이_그대로면_새_revision을_만들지_않는다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        botManagementService.updateSettings(botId, myWorkspaceId,
                only("테스트 쇼핑몰", null, null, "상담봇", "#3366FF", "안녕하세요"));
        flushAndClear();

        assertThat(settingCount(botId)).isEqualTo(1);
    }

    @Test
    void 문의처는_하나만_남겨도_되고_빈_문자열로_지운다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        BotView view = botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, "", null, null, null));

        assertThat(view.contactUrl()).isNull();
        assertThat(view.contactText()).isEqualTo("고객센터 1588-0000");
    }

    @Test
    void 문의처를_둘_다_지우면_400() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, "", "", null, null, null)), CommonErrorCode.VALIDATION_FAILED);
        flushAndClear();
        assertThat(settingCount(botId)).isEqualTo(1);
    }

    @Test
    void 문의처_URL은_절대_http_https만_허용한다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        for (String bad : new String[] {"javascript:alert(1)", "/contact", "ftp://shop.com", "https://", "not a url"}) {
            assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                    only(null, null, bad, null, null, null)), CommonErrorCode.VALIDATION_FAILED);
        }
        BotView view = botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, "http://shop.com/help", null, null, null));
        assertThat(view.contactUrl()).isEqualTo("http://shop.com/help");
    }

    @Test
    void 색상은_RRGGBB만_허용한다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        for (String bad : new String[] {"red", "#FFF", "3366FF", "#GGGGGG", "#3366FF00"}) {
            assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                    only(null, null, null, null, bad, null)), CommonErrorCode.VALIDATION_FAILED);
        }
    }

    @Test
    void 필수_항목을_공백으로_보내면_400() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, null, "   ", null, null)), CommonErrorCode.VALIDATION_FAILED);
        assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                only(" ", null, null, null, null, null)), CommonErrorCode.VALIDATION_FAILED);
        assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, null, null, null, "")), CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 바꿀_항목이_하나도_없으면_400() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        assertError(() -> botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, null, null, null, null)), CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 남의_챗봇_설정은_고칠_수_없다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);

        assertError(() -> botManagementService.updateSettings(botId, otherWorkspaceId,
                only(null, null, null, "탈취", null, null)), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void 승인_전_챗봇은_설정을_고칠_수_없다() {
        Long candidate = chatbotService.createCandidateBot(myWorkspaceId);

        assertError(() -> botManagementService.updateSettings(candidate, myWorkspaceId,
                only(null, null, null, "이름", null, null)), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 꺼져_있거나_환불_차단_중이어도_설정은_고칠_수_있다() {
        Long botId = issuedBotWithSetting(myWorkspaceId);
        botManagementService.changeActivation(botId, myWorkspaceId, new ActivationRequest(false));
        chatbotService.setRefundBlock(botId, true);

        BotView view = botManagementService.updateSettings(botId, myWorkspaceId,
                only(null, null, null, "수정된 이름", null, null));

        assertThat(view.botName()).isEqualTo("수정된 이름");
        assertThat(view.manualActive()).isFalse();
        assertThat(view.refundBlocked()).isTrue();
    }
}
