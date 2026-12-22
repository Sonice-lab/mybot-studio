package com.ragdesk.platform.board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.dto.BoardPostSummary;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.global.response.PageResult;
import java.util.ArrayList;
import java.util.List;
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

// 조회 규칙을 실제 DB로 확인 (게시 상태만·최신순·번호 페이지·제목 검색·보이는 댓글 수·삭제 글 404). 데이터는 SQL로 넣고 테스트가 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class BoardPostServiceTest {

    private static final String GOOGLE = "https://accounts.google.com";

    @Autowired
    private BoardPostService postService;

    @Autowired
    private JdbcTemplate jdbc;

    private long adminId;
    private LoginUser client;
    private LoginUser admin;

    @BeforeEach
    void setUp() {
        long clientId = insertMember(Role.CLIENT, "ACTIVE");
        adminId = insertMember(Role.ADMIN, "ACTIVE");
        client = new LoginUser(clientId, Role.CLIENT);
        admin = new LoginUser(adminId, Role.ADMIN);
    }

    @Test
    void listShowsOnlyPublishedNoticesNewestFirstWithVisibleCommentCount() {
        long first = insertPost("NOTICE", "첫 공지", "PUBLISHED", true);
        long second = insertPost("NOTICE", "둘째 공지", "PUBLISHED", true);
        insertPost("NOTICE", "삭제된 공지", "DELETED", true);
        insertPost("EVENT", "이벤트", "PUBLISHED", true);
        insertComment(second, "VISIBLE");
        insertComment(second, "VISIBLE");
        insertComment(second, "DELETED"); // 삭제된 댓글은 세지 않는다

        PageResult<BoardPostSummary> page = postService.list(client, null, 1, null);

        assertThat(page.items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(second), String.valueOf(first));
        assertThat(page.items()).extracting(BoardPostSummary::commentCount).containsExactly(2L, 0L);
        assertThat(page.items()).extracting(BoardPostSummary::category).containsOnly(BoardPostCategory.NOTICE);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(BoardPostService.PAGE_SIZE);
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void listCanAlsoBeReadByAdmin() {
        long id = insertPost("NOTICE", "공지", "PUBLISHED", true);

        assertThat(postService.list(admin, null, 1, null).items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(id));
    }

    @Test
    void listIsSplitIntoPagesOfTenWithTotals() {
        List<Long> created = new ArrayList<>();
        for (int i = 1; i <= BoardPostService.PAGE_SIZE * 2 + 5; i++) {
            created.add(insertPost("NOTICE", "공지 " + i, "PUBLISHED", true));
        }

        PageResult<BoardPostSummary> first = postService.list(client, null, 1, null);
        PageResult<BoardPostSummary> second = postService.list(client, null, 2, null);
        PageResult<BoardPostSummary> third = postService.list(client, null, 3, null);

        assertThat(first.items()).hasSize(10);
        assertThat(second.items()).hasSize(10);
        assertThat(third.items()).hasSize(5);
        assertThat(first.totalElements()).isEqualTo(25);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(third.page()).isEqualTo(3);
        List<String> all = new ArrayList<>();
        for (PageResult<BoardPostSummary> p : List.of(first, second, third)) {
            all.addAll(p.items().stream().map(BoardPostSummary::id).toList());
        }
        // 겹침이 없고, 만든 글 전체가 최신순으로 나온다
        assertThat(all).doesNotHaveDuplicates()
            .containsExactlyElementsOf(created.reversed().stream().map(String::valueOf).toList());
    }

    @Test
    void pageBeyondTheLastIsEmptyButKeepsTotals() {
        insertPost("NOTICE", "공지", "PUBLISHED", true);

        PageResult<BoardPostSummary> page = postService.list(client, null, 5, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.page()).isEqualTo(5);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void noPostsGivesZeroTotalPages() {
        PageResult<BoardPostSummary> page = postService.list(client, null, 1, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.totalElements()).isZero();
        assertThat(page.totalPages()).isZero();
    }

    @Test
    void invalidPageIs400() {
        expectCode(() -> postService.list(client, null, 0, null), CommonErrorCode.VALIDATION_FAILED);
        expectCode(() -> postService.list(client, null, -3, null), CommonErrorCode.VALIDATION_FAILED);
        expectCode(() -> postService.list(client, null, BoardPostService.MAX_PAGE + 1, null),
            CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void keywordMatchesTitleOnlyIgnoringCaseAndSurroundingSpaces() {
        long hit = insertPost("NOTICE", "Payment 점검 안내", "PUBLISHED", true);
        insertPost("NOTICE", "토큰 안내", "PUBLISHED", true);
        insertPostWithContent("NOTICE", "다른 제목", "본문에 점검이 있음");

        PageResult<BoardPostSummary> byKorean = postService.list(client, null, 1, "  점검 ");
        PageResult<BoardPostSummary> byEnglish = postService.list(client, null, 1, "payment");

        assertThat(byKorean.items()).extracting(BoardPostSummary::id).containsExactly(String.valueOf(hit));
        assertThat(byKorean.totalElements()).isEqualTo(1);
        assertThat(byEnglish.items()).extracting(BoardPostSummary::id).containsExactly(String.valueOf(hit));
    }

    @Test
    void keywordSearchIsPagedAndExcludesDeletedPosts() {
        for (int i = 1; i <= 12; i++) {
            insertPost("NOTICE", "점검 공지 " + i, "PUBLISHED", true);
        }
        insertPost("NOTICE", "점검 삭제됨", "DELETED", true);
        insertPost("NOTICE", "다른 글", "PUBLISHED", true);

        PageResult<BoardPostSummary> first = postService.list(client, null, 1, "점검");
        PageResult<BoardPostSummary> second = postService.list(client, null, 2, "점검");

        assertThat(first.items()).hasSize(10);
        assertThat(second.items()).hasSize(2);
        assertThat(first.totalElements()).isEqualTo(12);
        assertThat(first.totalPages()).isEqualTo(2);
    }

    @Test
    void wildcardCharactersInKeywordAreSearchedAsPlainText() {
        long percent = insertPost("NOTICE", "100% 할인", "PUBLISHED", true);
        insertPost("NOTICE", "100 할인", "PUBLISHED", true);
        long underscore = insertPost("NOTICE", "a_b 안내", "PUBLISHED", true);
        insertPost("NOTICE", "axb 안내", "PUBLISHED", true);
        long bang = insertPost("NOTICE", "긴급! 점검", "PUBLISHED", true);

        assertThat(postService.list(client, null, 1, "100%").items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(percent));
        assertThat(postService.list(client, null, 1, "a_b").items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(underscore));
        assertThat(postService.list(client, null, 1, "!").items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(bang));
        // '%' 하나만 넣어도 모든 글이 나오지 않고 '%'가 들어간 제목만 나온다
        assertThat(postService.list(client, null, 1, "%").items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(percent));
    }

    @Test
    void blankKeywordMeansNoSearchAndTooLongKeywordIs400() {
        insertPost("NOTICE", "공지", "PUBLISHED", true);

        assertThat(postService.list(client, null, 1, "   ").items()).hasSize(1);
        assertThat(postService.list(client, null, 1, "").items()).hasSize(1);
        expectCode(() -> postService.list(client, null, 1, "가".repeat(BoardPostService.MAX_KEYWORD_LENGTH + 1)),
            CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void titlePatternEscapesSpecialCharacters() {
        assertThat(BoardPostService.titlePattern(null)).isNull();
        assertThat(BoardPostService.titlePattern("  ")).isNull();
        assertThat(BoardPostService.titlePattern(" 점검 ")).isEqualTo("%점검%");
        assertThat(BoardPostService.titlePattern("50%_!")).isEqualTo("%50!%!_!!%");
    }

    @Test
    void detailReturnsPlainTextContentAndSettings() {
        long id = insertPost("NOTICE", "점검 안내", "PUBLISHED", false);
        insertComment(id, "VISIBLE");

        BoardPostDetail detail = postService.get(client, id);

        assertThat(detail.id()).isEqualTo(String.valueOf(id));
        assertThat(detail.title()).isEqualTo("점검 안내");
        assertThat(detail.content()).isEqualTo("본문 <b>그대로</b>");
        assertThat(detail.commentsEnabled()).isFalse();
        assertThat(detail.commentCount()).isEqualTo(1);
        assertThat(detail.createdAt()).isNotNull();
    }

    @Test
    void deletedOrMissingPostIsNotFound() {
        long deleted = insertPost("NOTICE", "삭제됨", "DELETED", true);

        expectCode(() -> postService.get(client, deleted), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> postService.get(client, Long.MAX_VALUE), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void clientWithoutProfileIsRejectedBeforeReading() {
        long memberId = insertMember(Role.CLIENT, "PROFILE_REQUIRED");
        LoginUser noProfile = new LoginUser(memberId, Role.CLIENT);

        expectCode(() -> postService.list(noProfile, null, 1, null), AccountErrorCode.PROFILE_REQUIRED);
        expectCode(() -> postService.get(noProfile, 1L), AccountErrorCode.PROFILE_REQUIRED);
    }

    @Test
    void unknownMemberIsUnauthenticated() {
        expectCode(() -> postService.list(new LoginUser(-1L, Role.CLIENT), null, 1, null),
            CommonErrorCode.UNAUTHENTICATED);
    }

    // ----- 데이터 준비 (다른 모듈 엔티티를 쓰지 않고 SQL로) -----

    private long insertMember(Role role, String status) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, 'board@example.com', ?, ?)",
            GOOGLE, "board-" + UUID.randomUUID(), role.name(), status);
        return lastId();
    }

    private long insertPost(String category, String title, String status, boolean commentsEnabled) {
        jdbc.update("""
                INSERT INTO board_posts (category, title, content, comments_enabled, status, author_id)
                VALUES (?, ?, '본문 <b>그대로</b>', ?, ?, ?)
                """, category, title, commentsEnabled, status, adminId);
        return lastId();
    }

    private long insertPostWithContent(String category, String title, String content) {
        jdbc.update("""
                INSERT INTO board_posts (category, title, content, comments_enabled, status, author_id)
                VALUES (?, ?, ?, TRUE, 'PUBLISHED', ?)
                """, category, title, content, adminId);
        return lastId();
    }

    private void insertComment(long postId, String status) {
        jdbc.update("INSERT INTO board_comments (post_id, author_id, content, status) VALUES (?, ?, '댓글', ?)",
            postId, adminId, status);
    }

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static void expectCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }
}
