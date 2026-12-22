package com.ragdesk.platform.board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.board.dto.BoardCommentView;
import com.ragdesk.platform.board.error.BoardErrorCode;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

// 댓글 규칙을 실제 DB로 확인 (허용 여부 409, 삭제 글 404, 권한 403, 소프트 삭제, 커서, 분당 제한). 테스트가 끝나면 롤백
// 회원은 테스트마다 새로 만들므로(ID가 겹치지 않음) 분당 제한 기록이 다른 테스트에 영향을 주지 않는다
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class BoardCommentServiceTest {

    private static final String GOOGLE = "https://accounts.google.com";

    @Autowired
    private BoardCommentService commentService;

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager entityManager;

    private LoginUser admin;
    private LoginUser client;
    private LoginUser otherClient;
    private long post;

    @BeforeEach
    void setUp() {
        admin = new LoginUser(insertMember(Role.ADMIN, "운영자 A"), Role.ADMIN);
        client = new LoginUser(insertMember(Role.CLIENT, "홍길동"), Role.CLIENT);
        otherClient = new LoginUser(insertMember(Role.CLIENT, null), Role.CLIENT);
        post = insertPost("PUBLISHED", true);
    }

    @Test
    void createSavesVisibleCommentWithAuthorFromLoginAndShowsMaskedNameAndRole() {
        BoardCommentView created = commentService.create(client, post, "<b>안녕하세요</b>");
        entityManager.flush();

        assertThat(created.postId()).isEqualTo(String.valueOf(post));
        assertThat(created.authorName()).isEqualTo("홍*동"); // 고객 이름은 가려서 내려준다
        assertThat(created.authorRole()).isEqualTo(Role.CLIENT);
        assertThat(created.mine()).isTrue();
        assertThat(created.content()).isEqualTo("<b>안녕하세요</b>"); // HTML을 해석하지 않고 그대로
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM board_comments WHERE id = ?",
            Long.parseLong(created.id()));
        assertThat(row.get("status")).isEqualTo("VISIBLE");
        assertThat(row.get("author_id")).isEqualTo(client.id());
        assertThat(row.get("post_id")).isEqualTo(post);
    }

    @Test
    void adminCanCommentToo() {
        BoardCommentView created = commentService.create(admin, post, "운영자 댓글");

        assertThat(created.authorRole()).isEqualTo(Role.ADMIN);
        assertThat(created.authorName()).isNull(); // 운영자는 이름 대신 역할("운영자")로 표시
    }

    @Test
    void commentsDisabledPostRejectsNewCommentsButStillReadable() {
        insertComment(post, client.id(), "VISIBLE");
        jdbc.update("UPDATE board_posts SET comments_enabled = FALSE WHERE id = ?", post);
        long before = commentCount(post);

        expectCode(() -> commentService.create(client, post, "새 댓글"), BoardErrorCode.COMMENTS_DISABLED);

        assertThat(commentCount(post)).isEqualTo(before);
        // 기존 댓글은 읽을 수 있다
        assertThat(commentService.list(otherClient, post, null).items()).hasSize(1);
    }

    @Test
    void reEnablingCommentsAllowsWritingAgain() {
        jdbc.update("UPDATE board_posts SET comments_enabled = FALSE WHERE id = ?", post);
        expectCode(() -> commentService.create(client, post, "막힘"), BoardErrorCode.COMMENTS_DISABLED);

        jdbc.update("UPDATE board_posts SET comments_enabled = TRUE WHERE id = ?", post);
        entityManager.clear(); // SQL로 바꾼 값을 서비스가 다시 읽도록, 앞에서 읽어 둔 글을 영속성 컨텍스트에서 비운다

        assertThat(commentService.create(client, post, "다시 가능").content()).isEqualTo("다시 가능");
    }

    @Test
    void deletedOrMissingPostIsNotFoundForListAndCreate() {
        long deleted = insertPost("DELETED", true);

        expectCode(() -> commentService.list(client, deleted, null), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> commentService.create(client, deleted, "댓글"), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> commentService.list(client, Long.MAX_VALUE, null), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void listIsOldestFirstWithoutDeletedAndMarksOwnComments() {
        long first = insertComment(post, client.id(), "VISIBLE");
        insertComment(post, otherClient.id(), "DELETED");
        long third = insertComment(post, otherClient.id(), "VISIBLE");

        List<BoardCommentView> asClient = commentService.list(client, post, null).items();
        List<BoardCommentView> asOther = commentService.list(otherClient, post, null).items();

        assertThat(asClient).extracting(BoardCommentView::id)
            .containsExactly(String.valueOf(first), String.valueOf(third));
        assertThat(asClient).extracting(BoardCommentView::mine).containsExactly(true, false);
        assertThat(asOther).extracting(BoardCommentView::mine).containsExactly(false, true);
        // 이름이 등록되지 않은 회원은 authorName이 null
        assertThat(asClient.get(1).authorName()).isNull();
        assertThat(asClient.get(1).authorRole()).isEqualTo(Role.CLIENT);
        // 이름이 있는 고객은 목록에서도 가린 이름, 운영자는 이름이 나오지 않는다
        assertThat(asClient.get(0).authorName()).isEqualTo("홍*동");
    }

    @Test
    void listHidesAdminNameAndMasksClientNameInResponse() {
        insertComment(post, admin.id(), "VISIBLE");
        insertComment(post, client.id(), "VISIBLE");

        List<BoardCommentView> items = commentService.list(otherClient, post, null).items();

        assertThat(items).extracting(BoardCommentView::authorName).containsExactly(null, "홍*동");
        assertThat(items).extracting(BoardCommentView::authorRole).containsExactly(Role.ADMIN, Role.CLIENT);
    }

    @Test
    void listFollowsCursorWithoutOverlap() {
        List<Long> created = new ArrayList<>();
        for (int i = 0; i < BoardCommentService.PAGE_SIZE + 5; i++) {
            created.add(insertComment(post, client.id(), "VISIBLE"));
        }

        CursorPage<BoardCommentView> firstPage = commentService.list(client, post, null);
        assertThat(firstPage.items()).hasSize(BoardCommentService.PAGE_SIZE);
        assertThat(firstPage.nextCursor()).isNotNull();

        CursorPage<BoardCommentView> secondPage = commentService.list(client, post, firstPage.nextCursor());
        assertThat(secondPage.items()).hasSize(5);
        assertThat(secondPage.nextCursor()).isNull();

        List<String> all = new ArrayList<>(firstPage.items().stream().map(BoardCommentView::id).toList());
        all.addAll(secondPage.items().stream().map(BoardCommentView::id).toList());
        assertThat(all).containsExactlyElementsOf(created.stream().map(String::valueOf).toList()); // 오래된 순, 겹침 없음
    }

    @Test
    void malformedCursorIs400() {
        expectCode(() -> commentService.list(client, post, "!!bad!!"), CommonErrorCode.VALIDATION_FAILED);
    }

    @Test
    void authorCanDeleteOwnCommentAndItDisappearsFromList() {
        long comment = insertComment(post, client.id(), "VISIBLE");

        commentService.delete(client, comment);
        entityManager.flush();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM board_comments WHERE id = ?", comment);
        assertThat(row.get("status")).isEqualTo("DELETED"); // 행은 남아 있다
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(commentService.list(client, post, null).items()).isEmpty();
    }

    @Test
    void clientCannotDeleteOthersCommentButAdminCan() {
        long comment = insertComment(post, client.id(), "VISIBLE");

        expectCode(() -> commentService.delete(otherClient, comment), CommonErrorCode.FORBIDDEN);
        assertThat(jdbc.queryForObject("SELECT status FROM board_comments WHERE id = ?", String.class, comment))
            .isEqualTo("VISIBLE");

        commentService.delete(admin, comment);
        entityManager.flush();

        assertThat(jdbc.queryForObject("SELECT status FROM board_comments WHERE id = ?", String.class, comment))
            .isEqualTo("DELETED");
    }

    @Test
    void deletingTwiceOrMissingOrUnderDeletedPostIs404() {
        long comment = insertComment(post, client.id(), "VISIBLE");
        commentService.delete(client, comment);

        expectCode(() -> commentService.delete(client, comment), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> commentService.delete(client, Long.MAX_VALUE), CommonErrorCode.RESOURCE_NOT_FOUND);

        long deletedPost = insertPost("DELETED", true);
        long orphan = insertComment(deletedPost, client.id(), "VISIBLE");
        expectCode(() -> commentService.delete(client, orphan), CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void sixthCommentInAMinuteIsRateLimitedAndNotStored() {
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS; i++) {
            commentService.create(client, post, "댓글 " + i);
        }
        long before = commentCount(post);

        expectCode(() -> commentService.create(client, post, "여섯 번째"), CommonErrorCode.RATE_LIMITED);

        assertThat(commentCount(post)).isEqualTo(before);
        // 다른 회원은 영향을 받지 않는다
        commentService.create(otherClient, post, "다른 회원 댓글");
    }

    @Test
    void rejectedRequestsDoNotUseUpTheLimit() {
        jdbc.update("UPDATE board_posts SET comments_enabled = FALSE WHERE id = ?", post);
        for (int i = 0; i < BoardCommentRateLimiter.MAX_COMMENTS + 2; i++) {
            expectCode(() -> commentService.create(client, post, "막힌 댓글"), BoardErrorCode.COMMENTS_DISABLED);
        }

        jdbc.update("UPDATE board_posts SET comments_enabled = TRUE WHERE id = ?", post);
        entityManager.clear(); // 위와 같은 이유

        // 댓글이 막혀 있는 동안의 시도는 횟수에 들어가지 않아, 허용으로 바꾸자마자 쓸 수 있다
        commentService.create(client, post, "이제 가능");
    }

    @Test
    void unknownMemberIsUnauthenticated() {
        expectCode(() -> commentService.list(new LoginUser(-1L, Role.CLIENT), post, null),
            CommonErrorCode.UNAUTHENTICATED);
        expectCode(() -> commentService.create(new LoginUser(-1L, Role.CLIENT), post, "댓글"),
            CommonErrorCode.UNAUTHENTICATED);
    }

    // ----- 데이터 준비 -----

    private long insertMember(Role role, String name) {
        jdbc.update("INSERT INTO members (issuer, subject, email, name, role, status) "
                + "VALUES (?, ?, 'board@example.com', ?, ?, 'ACTIVE')",
            GOOGLE, "board-c-" + UUID.randomUUID(), name, role.name());
        return lastId();
    }

    private long insertPost(String status, boolean commentsEnabled) {
        jdbc.update("""
                INSERT INTO board_posts (category, title, content, comments_enabled, status, author_id)
                VALUES ('NOTICE', '공지', '본문', ?, ?, ?)
                """, commentsEnabled, status, admin.id());
        return lastId();
    }

    private long insertComment(long postId, long authorId, String status) {
        jdbc.update("INSERT INTO board_comments (post_id, author_id, content, status) VALUES (?, ?, '댓글', ?)",
            postId, authorId, status);
        return lastId();
    }

    private long commentCount(long postId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM board_comments WHERE post_id = ?", Long.class, postId);
    }

    private long lastId() {
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static void expectCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }
}
