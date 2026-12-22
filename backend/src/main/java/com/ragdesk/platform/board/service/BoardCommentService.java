package com.ragdesk.platform.board.service;

import com.ragdesk.platform.account.service.AccountService;
import com.ragdesk.platform.account.service.MemberProfile;
import com.ragdesk.platform.board.dto.BoardCommentView;
import com.ragdesk.platform.board.entity.BoardComment;
import com.ragdesk.platform.board.entity.BoardCommentStatus;
import com.ragdesk.platform.board.entity.BoardPost;
import com.ragdesk.platform.board.entity.BoardPostStatus;
import com.ragdesk.platform.board.error.BoardErrorCode;
import com.ragdesk.platform.board.repository.BoardCommentRepository;
import com.ragdesk.platform.board.repository.BoardPostRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.auth.Role;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

// 댓글 목록·작성·삭제 (API-10-06~08). 로그인한 클라이언트·운영자 (BR-BRD-03)
// 작성자는 로그인 정보로만 정하고, 이름·역할 표시는 account 계약(findMemberProfiles)으로 가져온다
@Service
public class BoardCommentService {

    static final int PAGE_SIZE = 30; // API-10-06은 limit 요청 값이 없음 → 고정

    private final AccountService accountService;
    private final BoardPostRepository postRepository;
    private final BoardCommentRepository commentRepository;
    private final BoardCommentRateLimiter rateLimiter;
    private final Clock clock;

    public BoardCommentService(AccountService accountService, BoardPostRepository postRepository,
                               BoardCommentRepository commentRepository, BoardCommentRateLimiter rateLimiter,
                               Clock clock) {
        this.accountService = accountService;
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    // API-10-06. 보이는 댓글만 오래된 순 30건. 댓글을 막아 둔 글도 읽을 수 있고, 삭제되었거나 없는 글은 404
    @Transactional(readOnly = true)
    public CursorPage<BoardCommentView> list(LoginUser loginUser, long postId, String cursor) {
        accountService.requireActiveMember(loginUser);
        Long cursorId = BoardCursor.decode(cursor);
        findPublishedPost(postId);

        // 1건 더 읽어서 다음 페이지가 있는지 판단
        List<BoardComment> rows = commentRepository.findPage(postId, BoardCommentStatus.VISIBLE, cursorId,
            Limit.of(PAGE_SIZE + 1));
        boolean hasMore = rows.size() > PAGE_SIZE;
        List<BoardComment> page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));
        if (page.isEmpty()) {
            return new CursorPage<>(List.of(), null);
        }

        // 작성자 이름·역할은 한 번의 조회로 가져온다
        Map<Long, MemberProfile> profiles = accountService.findMemberProfiles(
            page.stream().map(BoardComment::getAuthorId).distinct().toList());
        List<BoardCommentView> items = page.stream()
            .map(comment -> toView(comment, loginUser, profiles.get(comment.getAuthorId())))
            .toList();
        String nextCursor = hasMore ? BoardCursor.encode(page.getLast().getId()) : null;
        return new CursorPage<>(items, nextCursor);
    }

    // API-10-07. 순서: 로그인 → 글 확인(404) → 댓글 허용 확인(409) → 연속 작성 제한(429) → 저장
    // 막힌 요청이 제한 횟수를 쓰지 않도록 제한 확인을 마지막에 한다
    @Transactional
    public BoardCommentView create(LoginUser loginUser, long postId, String content) {
        accountService.requireActiveMember(loginUser);
        BoardPost post = findPublishedPost(postId);
        if (!post.isCommentsEnabled()) {
            throw new BusinessException(BoardErrorCode.COMMENTS_DISABLED);
        }
        rateLimiter.check(loginUser.id());

        BoardComment comment = commentRepository.save(
            BoardComment.write(postId, loginUser.id(), content, Instant.now(clock)));
        MemberProfile profile = accountService.findMemberProfiles(List.of(loginUser.id())).get(loginUser.id());
        return toView(comment, loginUser, profile);
    }

    // API-10-08. 본인 댓글은 본인이, 모든 댓글은 운영자가 지울 수 있다. 소프트 삭제 (상태와 삭제 시각만 기록)
    // 삭제되었거나 없는 댓글, 삭제된 글의 댓글은 404. 타인 댓글을 지우려는 클라이언트는 403
    @Transactional
    public void delete(LoginUser loginUser, long commentId) {
        accountService.requireActiveMember(loginUser);
        BoardComment comment = commentRepository.findByIdAndStatus(commentId, BoardCommentStatus.VISIBLE)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
        findPublishedPost(comment.getPostId());

        // loginUser.role()은 requireActiveMember가 DB의 역할과 같은지 확인한 값이다
        boolean mine = comment.getAuthorId().equals(loginUser.id());
        if (!mine && loginUser.role() != Role.ADMIN) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        comment.delete(Instant.now(clock));
    }

    private BoardPost findPublishedPost(long postId) {
        return postRepository.findByIdAndStatus(postId, BoardPostStatus.PUBLISHED)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
    }

    private static BoardCommentView toView(BoardComment comment, LoginUser viewer, MemberProfile profile) {
        return new BoardCommentView(
            String.valueOf(comment.getId()),
            String.valueOf(comment.getPostId()),
            authorName(profile),
            profile == null ? null : profile.role(),
            comment.getAuthorId().equals(viewer.id()),
            comment.getContent(),
            comment.getCreatedAt());
    }

    // 운영자는 이름 대신 역할("운영자")로 보이도록 null, 고객은 이름을 가려서 내려준다
    private static String authorName(MemberProfile profile) {
        if (profile == null || profile.role() == Role.ADMIN) {
            return null;
        }
        return AuthorNameMasker.mask(profile.name());
    }
}
