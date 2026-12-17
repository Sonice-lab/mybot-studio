package com.ragdesk.platform.board.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.board.dto.BoardPostDetail;
import com.ragdesk.platform.board.dto.BoardPostSummary;
import com.ragdesk.platform.board.entity.BoardCommentStatus;
import com.ragdesk.platform.board.entity.BoardPost;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.board.entity.BoardPostStatus;
import com.ragdesk.platform.board.repository.BoardCommentRepository;
import com.ragdesk.platform.board.repository.BoardPostRepository;
import com.ragdesk.platform.board.repository.PostCommentCount;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 게시글 조회(API-10-01·02)와 운영자 작성·수정·삭제(API-10-03~05)
// 조회: 로그인한 클라이언트·운영자만 (BR-BRD-02). 순서: 로그인 사용자 확인 → cursor 형식 확인 → 조회
// 작성·수정·삭제: 활성 운영자만 (BR-BRD-01). 권한 확인을 가장 먼저 해서 글이 있는지 없는지를 클라이언트에게 드러내지 않음
@Service
public class BoardPostService {

    static final int PAGE_SIZE = 30; // API-10-01은 limit 요청 값이 없음 → api.md 2장 목록 기본값 30으로 고정

    private final AccountService accountService;
    private final BoardPostRepository postRepository;
    private final BoardCommentRepository commentRepository;
    private final Clock clock;

    public BoardPostService(AccountService accountService, BoardPostRepository postRepository,
                            BoardCommentRepository commentRepository, Clock clock) {
        this.accountService = accountService;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.clock = clock;
    }

    // category가 없으면 공지. 게시 상태 글만 최신순 30건
    @Transactional(readOnly = true)
    public CursorPage<BoardPostSummary> list(LoginUser loginUser, BoardPostCategory category, String cursor) {
        accountService.requireActiveMember(loginUser);
        Long cursorId = BoardCursor.decode(cursor);
        BoardPostCategory target = category == null ? BoardPostCategory.NOTICE : category;

        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<BoardPost> rows = postRepository.findPage(target, BoardPostStatus.PUBLISHED, cursorId,
            Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<BoardPost> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));
        if (page.isEmpty()) {
            return new CursorPage<>(List.of(), null);
        }

        Map<Long, Long> counts = visibleCommentCounts(page.stream().map(BoardPost::getId).toList());
        List<BoardPostSummary> items = page.stream()
            .map(post -> BoardPostSummary.from(post, counts.getOrDefault(post.getId(), 0L)))
            .toList();
        String nextCursor = hasMore ? BoardCursor.encode(page.getLast().getId()) : null;
        return new CursorPage<>(items, nextCursor);
    }

    // 삭제되었거나 없는 글은 같은 404
    @Transactional(readOnly = true)
    public BoardPostDetail get(LoginUser loginUser, long postId) {
        accountService.requireActiveMember(loginUser);
        BoardPost post = findPublished(postId);
        long commentCount = commentRepository.countByPostIdAndStatus(postId, BoardCommentStatus.VISIBLE);
        return BoardPostDetail.from(post, commentCount);
    }

    // API-10-03. 작성자는 로그인 정보로만 정한다. P0는 공지만 허용 (category가 없으면 공지)
    // 새 글에는 댓글이 없으므로 commentCount는 0
    @Transactional
    public BoardPostDetail create(LoginUser loginUser, BoardPostCategory category, String title, String content,
                                  Boolean commentsEnabled) {
        accountService.requireActiveAdmin(loginUser);
        BoardPostCategory target = category == null ? BoardPostCategory.NOTICE : category;
        if (target != BoardPostCategory.NOTICE) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
        boolean enabled = commentsEnabled == null || commentsEnabled;
        BoardPost post = postRepository.save(
            BoardPost.publish(target, title, content, enabled, loginUser.id(), Instant.now(clock)));
        return BoardPostDetail.from(post, 0);
    }

    // API-10-04. 모든 활성 운영자가 서로의 글을 고칠 수 있다 (담당 개념 없음, BR-BRD-01). 분류는 바꾸지 않는다
    // 글을 잠그고 읽는다: 다른 운영자의 삭제와 겹쳐도 삭제된 글이 되살아나지 않는다 (삭제가 먼저면 404)
    @Transactional
    public BoardPostDetail update(LoginUser loginUser, long postId, String title, String content,
                                  boolean commentsEnabled) {
        accountService.requireActiveAdmin(loginUser);
        BoardPost post = findPublishedForUpdate(postId);
        post.update(title, content, commentsEnabled, Instant.now(clock));
        long commentCount = commentRepository.countByPostIdAndStatus(postId, BoardCommentStatus.VISIBLE);
        return BoardPostDetail.from(post, commentCount);
    }

    // API-10-05. 소프트 삭제: 상태만 DELETED로 바꾸고 삭제 시각을 남긴다. 달린 댓글은 그대로 두고 조회되지 않는다
    // 수정과 같은 이유로 글을 잠그고 읽는다
    @Transactional
    public void delete(LoginUser loginUser, long postId) {
        accountService.requireActiveAdmin(loginUser);
        findPublishedForUpdate(postId).delete(Instant.now(clock));
    }

    // 삭제되었거나 없는 글은 같은 404
    private BoardPost findPublished(long postId) {
        return postRepository.findByIdAndStatus(postId, BoardPostStatus.PUBLISHED)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    // 수정·삭제 전용: 글 행을 잠근 뒤 게시 상태인지 확인한다. 앞서 끝난 다른 운영자의 삭제는 잠금을 얻은 뒤 보이므로 404가 된다
    private BoardPost findPublishedForUpdate(long postId) {
        return postRepository.findByIdForUpdate(postId)
            .filter(BoardPost::isPublished)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    // 글이 여러 개여도 그룹 쿼리 1번. 댓글이 없는 글은 맵에 없으므로 호출하는 쪽이 0으로 처리
    private Map<Long, Long> visibleCommentCounts(List<Long> postIds) {
        Map<Long, Long> counts = new HashMap<>();
        for (PostCommentCount row : commentRepository.countByPostIds(postIds, BoardCommentStatus.VISIBLE)) {
            counts.put(row.postId(), row.count());
        }
        return counts;
    }
}
