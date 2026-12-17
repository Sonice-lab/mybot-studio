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
import com.ragdesk.platform.global.response.CursorPage;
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

// 조회 규칙을 실제 DB로 확인 (게시 상태만·최신순·커서·보이는 댓글 수·삭제 글 404). 데이터는 SQL로 넣고 테스트가 끝나면 롤백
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

        CursorPage<BoardPostSummary> page = postService.list(client, null, null);

        assertThat(page.items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(second), String.valueOf(first));
        assertThat(page.items()).extracting(BoardPostSummary::commentCount).containsExactly(2L, 0L);
        assertThat(page.items()).extracting(BoardPostSummary::category).containsOnly(BoardPostCategory.NOTICE);
        assertThat(page.nextCursor()).isNull();
    }

    @Test
    void listCanAlsoBeReadByAdmin() {
        long id = insertPost("NOTICE", "공지", "PUBLISHED", true);

        assertThat(postService.list(admin, null, null).items()).extracting(BoardPostSummary::id)
            .containsExactly(String.valueOf(id));
    }

    @Test
    void listFollowsCursorWithoutOverlapAndEndsWithNullCursor() {
        List<Long> created = new ArrayList<>();
        for (int i = 1; i <= BoardPostService.PAGE_SIZE + 5; i++) {
            created.add(insertPost("NOTICE", "공지 " + i, "PUBLISHED", true));
        }

        CursorPage<BoardPostSummary> firstPage = postService.list(client, null, null);
        assertThat(firstPage.items()).hasSize(BoardPostService.PAGE_SIZE);
        assertThat(firstPage.nextCursor()).isNotNull();

        CursorPage<BoardPostSummary> secondPage = postService.list(client, null, firstPage.nextCursor());
        assertThat(secondPage.items()).hasSize(5);
        assertThat(secondPage.nextCursor()).isNull();

        List<String> all = new ArrayList<>(firstPage.items().stream().map(BoardPostSummary::id).toList());
        all.addAll(secondPage.items().stream().map(BoardPostSummary::id).toList());
        // 겹침이 없고, 만든 글 전체가 최신순으로 나온다
        assertThat(all).doesNotHaveDuplicates()
            .containsExactlyElementsOf(created.reversed().stream().map(String::valueOf).toList());
    }

    @Test
    void malformedCursorIs400() {
        expectCode(() -> postService.list(client, null, "!!bad!!"), CommonErrorCode.VALIDATION_FAILED);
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

        expectCode(() -> postService.list(noProfile, null, null), AccountErrorCode.PROFILE_REQUIRED);
        expectCode(() -> postService.get(noProfile, 1L), AccountErrorCode.PROFILE_REQUIRED);
    }

    @Test
    void unknownMemberIsUnauthenticated() {
        expectCode(() -> postService.list(new LoginUser(-1L, Role.CLIENT), null, null),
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
