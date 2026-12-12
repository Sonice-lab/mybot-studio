package com.ragdesk.platform.application.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.chatbot.service.ChatbotService;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.external.storage.FileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    SubmissionReadControllerTest.ClockTestConfiguration.class
})
@ActiveProfiles("test")
@Transactional
class SubmissionReadControllerTest {

    private static final String HISTORY_URL =
        "/api/v1/production-jobs/{jobId}/submissions";
    private static final String FILE_URL =
        "/api/v1/submissions/{submissionId}/file";

    private static final Instant NOW = Instant.parse("2026-12-12T03:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatbotService chatbotService;

    @Autowired
    private FileStorage fileStorage;

    @Autowired
    private MutableClock testClock;

    private final List<String> createdKeys = new ArrayList<>();

    private Long customerId;
    private Long otherCustomerId;
    private Long otherAdminId;
    private Long jobId;
    private Long versionOneId;
    private Long versionTwoId;
    private byte[] versionOnePdf;
    private byte[] versionTwoPdf;

    @BeforeEach
    void setUp() throws IOException {
        testClock.setInstant(NOW);

        customerId = insertMember(Role.CLIENT);
        otherCustomerId = insertMember(Role.CLIENT);
        Long assignedAdminId = insertMember(Role.ADMIN);
        otherAdminId = insertMember(Role.ADMIN);

        Long workspaceId = insertWorkspace(customerId);
        insertWorkspace(otherCustomerId);
        Long botId = chatbotService.createCandidateBot(workspaceId);

        jdbcTemplate.update("""
            INSERT INTO support_rooms (
                workspace_id, bot_id, type, status,
                assigned_admin_id, last_activity_at
            )
            VALUES (?, ?, 'PRODUCTION', 'OPEN', ?, NOW(6))
            """, workspaceId, botId, assignedAdminId);
        Long roomId = lastInsertedId();

        jdbcTemplate.update("""
            INSERT INTO production_jobs (room_id, bot_id, kind, status, open_slot)
            VALUES (?, ?, 'INITIAL', 'REVIEWING', 1)
            """, roomId, botId);
        jobId = lastInsertedId();

        versionOnePdf = createPdf(1);
        versionTwoPdf = createPdf(2);
        versionOneId = insertSubmission(1, 1, versionOnePdf);
        versionTwoId = insertSubmission(2, 2, versionTwoPdf);

        jdbcTemplate.update("""
            UPDATE production_jobs SET current_submission_id = ? WHERE id = ?
            """, versionTwoId, jobId);

        insertQuestion(versionOneId, "이전 제출본의 질문");
        insertQuestion(versionTwoId, "최신 제출본의 질문");
    }

    @AfterEach
    void deleteTestFiles() {
        for (String key : createdKeys) {
            fileStorage.delete(key);
        }
    }

    @Test
    void 생성_시각이_같아도_ID_역순으로_페이지를_나누고_이전_제출본을_반환한다()
        throws Exception {

        ResultActions firstPage = mockMvc.perform(asUser(
                get(HISTORY_URL, jobId).param("limit", "1"), customerId, Role.CLIENT
            ))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].id").value(versionTwoId.toString()))
            .andExpect(jsonPath("$.data.items[0].version").value(2))
            .andExpect(jsonPath("$.data.items[0].testQuestions[0].text")
                .value("최신 제출본의 질문"))
            .andExpect(jsonPath("$.data.items[0].testQuestions[0].expectedPages")
                .hasJsonPath())
            .andExpect(jsonPath("$.data.items[0].testQuestions[0].expectedPages")
                .value(nullValue()))
            .andExpect(jsonPath("$.data.nextCursor").isNotEmpty());

        String cursor = JsonPath.read(
            firstPage.andReturn().getResponse().getContentAsString(),
            "$.data.nextCursor"
        );

        mockMvc.perform(asUser(
                get(HISTORY_URL, jobId).param("limit", "1").param("cursor", cursor),
                customerId, Role.CLIENT
            ))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].id").value(versionOneId.toString()))
            .andExpect(jsonPath("$.data.items[0].version").value(1))
            .andExpect(jsonPath("$.data.items[0].testQuestions[0].text")
                .value("이전 제출본의 질문"))
            .andExpect(jsonPath("$.data.nextCursor").hasJsonPath())
            .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void 잘못된_커서는_400을_반환한다() throws Exception {
        mockMvc.perform(asUser(
                get(HISTORY_URL, jobId).param("cursor", "***"),
                customerId, Role.CLIENT
            ))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 소유_고객은_각_버전의_링크로_그_버전의_PDF를_다운로드할_수_있다()
        throws Exception {

        URI olderUrl = issueLink(versionOneId, customerId, Role.CLIENT);
        URI latestUrl = issueLink(versionTwoId, customerId, Role.CLIENT);

        assertThat(olderUrl).isNotEqualTo(latestUrl);

        mockMvc.perform(asUser(get(olderUrl), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PDF))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(header().string(
                HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"submission.pdf\""
            ))
            .andExpect(content().bytes(versionOnePdf));

        mockMvc.perform(asUser(get(latestUrl), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(content().bytes(versionTwoPdf));
    }

    @Test
    void 비담당_운영자도_이력을_조회하고_이전_PDF를_다운로드할_수_있다()
        throws Exception {

        mockMvc.perform(asUser(get(HISTORY_URL, jobId), otherAdminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(2));

        URI url = issueLink(versionOneId, otherAdminId, Role.ADMIN);

        mockMvc.perform(asUser(get(url), otherAdminId, Role.ADMIN))
            .andExpect(status().isOk())
            .andExpect(content().bytes(versionOnePdf));
    }

    @Test
    void 타_고객과_미존재_ID의_이력_및_파일_요청은_404를_반환한다()
        throws Exception {

        assertNotFound(asUser(get(HISTORY_URL, jobId), otherCustomerId, Role.CLIENT));
        assertNotFound(asUser(get(FILE_URL, versionOneId), otherCustomerId, Role.CLIENT));
        assertNotFound(asUser(get(HISTORY_URL, Long.MAX_VALUE), customerId, Role.CLIENT));
        assertNotFound(asUser(get(FILE_URL, Long.MAX_VALUE), customerId, Role.CLIENT));
    }

    @Test
    void 발급받은_링크는_다른_계정에_전달해도_사용할_수_없다()
        throws Exception {

        URI customerUrl = issueLink(versionOneId, customerId, Role.CLIENT);

        assertNotFound(asUser(get(customerUrl), otherCustomerId, Role.CLIENT));
        // 파일 조회 권한이 있는 운영자도 고객에게 발급된 링크는 사용할 수 없다.
        assertNotFound(asUser(get(customerUrl), otherAdminId, Role.ADMIN));
    }

    @Test
    void 발급_후_299초에는_열리고_300초부터_만료된다() throws Exception {
        URI url = issueLink(versionOneId, customerId, Role.CLIENT);

        testClock.setInstant(NOW.plusSeconds(299));
        mockMvc.perform(asUser(get(url), customerId, Role.CLIENT))
            .andExpect(status().isOk())
            .andExpect(content().bytes(versionOnePdf));

        testClock.setInstant(NOW.plusSeconds(300));
        assertNotFound(asUser(get(url), customerId, Role.CLIENT));
    }

    private URI issueLink(Long submissionId, Long actorId, Role role) throws Exception {
        String response = mockMvc.perform(asUser(get(FILE_URL, submissionId), actorId, role))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.data.expiresAt")
                .value(NOW.plus(Duration.ofMinutes(5)).toString()))
            .andExpect(jsonPath("$.data.url").isNotEmpty())
            .andReturn().getResponse().getContentAsString();

        String issuedUrl = JsonPath.read(response, "$.data.url");
        URI url = URI.create(issuedUrl);

        assertThat(url.getPath())
            .isEqualTo("/api/v1/submissions/" + submissionId + "/file/content");
        return url;
    }

    private void assertNotFound(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private MockHttpServletRequestBuilder asUser(
        MockHttpServletRequestBuilder request,
        Long userId,
        Role role
    ) {
        return request
            .header("X-Dev-User-Id", userId.toString())
            .header("X-Dev-Role", role.name());
    }

    private Long insertSubmission(int version, int pageCount, byte[] pdf) {
        String key = "submissions/" + UUID.randomUUID() + ".pdf";
        createdKeys.add(key);
        fileStorage.store(key, new ByteArrayInputStream(pdf));

        // 두 버전의 생성 시각을 같게 두어 ID 정렬과 커서 경계를 함께 검증한다.
        jdbcTemplate.update("""
            INSERT INTO submissions (
                created_at, job_id, version, object_key, filename, size_bytes,
                page_count, sha256, site_name, contact_text, submitted_by
            )
            VALUES (
                '2026-12-12 02:00:00.000000', ?, ?, ?, ?, ?,
                ?, ?, '테스트 상점', '고객센터', ?
            )
            """,
            jobId, version, key, "guide-v" + version + ".pdf", pdf.length,
            pageCount, new byte[32], customerId
        );

        return lastInsertedId();
    }

    private void insertQuestion(Long submissionId, String text) {
        jdbcTemplate.update("""
            INSERT INTO test_questions (submission_id, text, author_id, kind)
            VALUES (?, ?, ?, 'CUSTOMER')
            """, submissionId, text, customerId);
    }

    private Long insertMember(Role role) {
        String subject = UUID.randomUUID().toString();

        jdbcTemplate.update("""
            INSERT INTO members (issuer, subject, email, role, status)
            VALUES (?, ?, ?, ?, 'ACTIVE')
            """, "https://accounts.google.com", subject, subject + "@example.com", role.name());

        return lastInsertedId();
    }

    private Long insertWorkspace(Long memberId) {
        jdbcTemplate.update("INSERT INTO workspaces (member_id) VALUES (?)", memberId);
        return lastInsertedId();
    }

    private Long lastInsertedId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private byte[] createPdf(int pageCount) throws IOException {
        try (
            PDDocument document = new PDDocument();
            ByteArrayOutputStream output = new ByteArrayOutputStream()
        ) {
            for (int i = 0; i < pageCount; i++) {
                document.addPage(new PDPage());
            }

            document.save(output);
            return output.toByteArray();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockTestConfiguration {

        @Bean
        @Primary
        MutableClock submissionReadTestClock() {
            return new MutableClock(NOW);
        }
    }

    static final class MutableClock extends Clock {

        private volatile Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
