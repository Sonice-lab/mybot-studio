package com.ragdesk.platform.board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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

// 운영자 작성·수정·삭제 규칙을 실제 DB로 확인 (권한 403, 분류, 소프트 삭제, 404, 본문 그대로 저장). 테스트가 끝나면 롤백
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class BoardPostServiceWriteTest {

    private static final String GOOGLE = "https://accounts.google.com";

    @Autowired
    private BoardPostService postService;

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager entityManager;

    private LoginUser admin;
    private LoginUser otherAdmin;
    private LoginUser client;

    @BeforeEach
    void setUp() {
        admin = new LoginUser(insertMember(Role.ADMIN), Role.ADMIN);
        otherAdmin = new LoginUser(insertMember(Role.ADMIN), Role.ADMIN);
        client = new LoginUser(insertMember(Role.CLIENT), Role.CLIENT);
    }

    @Test
    void createStoresPublishedNoticeWithAuthorFromLogin() {
        BoardPostDetail created = postService.create(admin, null, "점검 안내", "<script>alert(1)</script>", null);
        entityManager.flush();

        assertThat(created.category()).isEqualTo(BoardPostCategory.NOTICE);
        assertThat(created.commentsEnabled()).isTrue(); // 생략하면 댓글 허용
        assertThat(created.commentCount()).isZero();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM board_posts WHERE id = ?",
            Long.parseLong(created.id()));
        assertThat(row.get("status")).isEqualTo("PUBLISHED");
        assertThat(row.get("author_id")).isEqualTo(admin.id());
        assertThat(row.get("content")).isEqualTo("<script>alert(1)</script>"); // HTML을 바꾸거나 해석하지 않고 그대로 저장
        assertThat(row.get("deleted_at")).isNull();
    }

    @Test
    void createRespectsCommentsEnabledFalse() {
        BoardPostDetail created = postService.create(admin, BoardPostCategory.NOTICE, "제목", "내용", false);

        assertThat(created.commentsEnabled()).isFalse();
    }

    @Test
    void createOtherThanNoticeIs400AndStoresNothing() {
        long before = count();

        expectCode(() -> postService.create(admin, BoardPostCategory.EVENT, "이벤트", "내용", true),
            CommonErrorCode.VALIDATION_FAILED);

        assertThat(count()).isEqualTo(before);
    }

    @Test
    void clientCannotCreateUpdateOrDelete() {
        long post = postByAdmin();
        long before = count();

        expectCode(() -> postService.create(client, null, "제목", "내용", true), CommonErrorCode.FORBIDDEN);
        expectCode(() -> postService.update(client, post, "수정", "내용", true), CommonErrorCode.FORBIDDEN);
        expectCode(() -> postService.delete(client, post), CommonErrorCode.FORBIDDEN);

        assertThat(count()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT status FROM board_posts WHERE id = ?", String.class, post))
            .isEqualTo("PUBLISHED");
    }

    @Test
    void clientGetsForbiddenEvenForMissingPostSoExistenceIsNotRevealed() {
        expectCode(() -> postService.update(client, Long.MAX_VALUE, "수정", "내용", true), CommonErrorCode.FORBIDDEN);
        expectCode(() -> postService.delete(client, Long.MAX_VALUE), CommonErrorCode.FORBIDDEN);
    }

    @Test
    void anyActiveAdminCanUpdateAndCategoryStaysTheSame() {
        long post = postByAdmin();

        BoardPostDetail updated = postService.update(otherAdmin, post, "새 제목", "새 본문", false);
        entityManager.flush();

        assertThat(updated.title()).isEqualTo("새 제목");
        assertThat(updated.commentsEnabled()).isFalse();
        assertThat(updated.category()).isEqualTo(BoardPostCategory.NOTICE);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM board_posts WHERE id = ?", post);
        assertThat(row.get("title")).isEqualTo("새 제목");
        assertThat(row.get("content")).isEqualTo("새 본문");
        assertThat(row.get("comments_enabled")).isIn(false, 0);
        assertThat(row.get("author_id")).isEqualTo(admin.id()); // 작성자는 바뀌지 않는다
    }

    @Test
    void deleteIsSoftAndPostDisappearsFromReads() {
        long post = postByAdmin();

        postService.delete(otherAdmin, post);
        entityManager.flush();

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM board_posts WHERE id = ?", post);
        assertThat(row.get("status")).isEqualTo("DELETED"); // 행은 남아 있다
        assertThat(row.get("deleted_at")).isNotNull();
        expectCode(() -> postService.get(client, post), CommonErrorCode.RESOURCE_NOT_FOUND);
        assertThat(postService.list(client, null, 1, null).items()).extracting(item -> item.id())
            .doesNotContain(String.valueOf(post));
    }

    @Test
    void updateOrDeleteOfDeletedOrMissingPostIs404() {
        long post = postByAdmin();
        postService.delete(admin, post);

        expectCode(() -> postService.update(admin, post, "수정", "내용", true), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> postService.delete(admin, post), CommonErrorCode.RESOURCE_NOT_FOUND);
        expectCode(() -> postService.update(admin, Long.MAX_VALUE, "수정", "내용", true),
            CommonErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void updateDoesNotCountDeletedComments() {
        long post = postByAdmin();
        jdbc.update("INSERT INTO board_comments (post_id, author_id, content, status) VALUES (?, ?, '댓글', 'VISIBLE')",
            post, admin.id());
        jdbc.update("INSERT INTO board_comments (post_id, author_id, content, status) VALUES (?, ?, '댓글', 'DELETED')",
            post, admin.id());

        assertThat(postService.update(admin, post, "수정", "내용", true).commentCount()).isEqualTo(1);
    }

    // ----- 데이터 준비 -----

    private long postByAdmin() {
        BoardPostDetail created = postService.create(admin, BoardPostCategory.NOTICE, "원래 제목", "원래 본문", true);
        entityManager.flush();
        return Long.parseLong(created.id());
    }

    private long count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM board_posts", Long.class);
    }

    private long insertMember(Role role) {
        jdbc.update("INSERT INTO members (issuer, subject, email, role, status) VALUES (?, ?, 'board@example.com', ?, 'ACTIVE')",
            GOOGLE, "board-w-" + UUID.randomUUID(), role.name());
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static void expectCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
            .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
    }
}
