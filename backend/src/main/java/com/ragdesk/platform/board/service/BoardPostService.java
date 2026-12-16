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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 게시글 조회 (API-10-01·02). 로그인한 클라이언트·운영자만 (BR-BRD-02)
// 순서: 로그인 사용자 확인 → cursor 형식 확인 → 조회. 로그인하지 않았다면 cursor가 틀려도 401이 먼저
@Service
public class BoardPostService {

    static final int PAGE_SIZE = 20; // API-10-01은 limit 요청 값이 없음 → 고정

    private final AccountService accountService;
    private final BoardPostRepository postRepository;
    private final BoardCommentRepository commentRepository;

    public BoardPostService(AccountService accountService, BoardPostRepository postRepository,
                            BoardCommentRepository commentRepository) {
        this.accountService = accountService;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
    }

    // category가 없으면 공지. 게시 상태 글만 최신순 20건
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
        BoardPost post = postRepository.findByIdAndStatus(postId, BoardPostStatus.PUBLISHED)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        long commentCount = commentRepository.countByPostIdAndStatus(postId, BoardCommentStatus.VISIBLE);
        return BoardPostDetail.from(post, commentCount);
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
