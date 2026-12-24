// 댓글 목록·작성·삭제 (C18·O16 공용, API-10-06·07·08)
// 오래된 순, "댓글 더 보기"로 이어서 불러옴. 글자로만 표시 (HTML 실행 금지)
// 삭제 버튼: 내 댓글(mine) 또는 운영자 (권한은 서버가 다시 검증)
import { useEffect, useState, type FormEvent } from 'react';
import { ApiError } from '../../shared/api/ApiError';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { boardApi } from './boardApi';
import {
  authorLabel,
  boardErrorMessage,
  formatDateTime,
  isNotFound,
} from './boardFormat';
import { ConfirmButton } from './ConfirmButton';
import { COMMENT_MAX, type BoardComment } from './types';

type ListState =
  | { status: 'loading' }
  | { status: 'error'; message: string }
  | {
      status: 'ready';
      items: BoardComment[];
      nextCursor: string | null;
    };

interface CommentSectionProps {
  postId: string;
  commentsEnabled: boolean;
  isAdmin: boolean;
}

export function CommentSection({
  postId,
  commentsEnabled,
  isAdmin,
}: CommentSectionProps) {
  const [state, setState] = useState<ListState>({ status: 'loading' });
  const [reloadKey, setReloadKey] = useState(0);
  const [moreLoading, setMoreLoading] = useState(false);
  const [message, setMessage] = useState<string | null>(null); // 작성·삭제 결과 안내
  // 글을 볼 때는 허용이었어도, 쓰는 순간 막혔다는 응답(409)이 오면 입력창을 숨김
  const [blocked, setBlocked] = useState(false);

  const [draft, setDraft] = useState('');
  const [posting, setPosting] = useState(false);
  const [postError, setPostError] = useState<string | null>(null);
  const [deletingId, setDeletingId] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const page = await boardApi.listComments(postId);
        if (!cancelled) {
          setState({
            status: 'ready',
            items: page.items,
            nextCursor: page.nextCursor,
          });
        }
      } catch (error) {
        if (!cancelled) {
          setState({
            status: 'error',
            message: boardErrorMessage(error, '댓글을 불러오지 못했습니다.'),
          });
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [postId, reloadKey]);

  const retry = () => {
    setState({ status: 'loading' });
    setReloadKey((key) => key + 1);
  };

  const loadMore = async () => {
    if (state.status !== 'ready' || !state.nextCursor) return;
    setMoreLoading(true);
    try {
      const page = await boardApi.listComments(postId, state.nextCursor);
      setState((prev) =>
        prev.status === 'ready'
          ? {
              status: 'ready',
              items: [...prev.items, ...page.items],
              nextCursor: page.nextCursor,
            }
          : prev,
      );
    } catch (error) {
      setMessage(boardErrorMessage(error, '댓글을 더 불러오지 못했습니다.'));
    } finally {
      setMoreLoading(false);
    }
  };

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const content = draft.trim();
    if (!content) {
      setPostError('댓글 내용을 입력해 주세요.');
      return;
    }
    if (content.length > COMMENT_MAX) {
      setPostError(`댓글은 ${COMMENT_MAX} 자 이하로 입력해 주세요.`);
      return;
    }
    setPosting(true);
    setPostError(null);
    setMessage(null);
    try {
      const created = await boardApi.createComment(postId, content);
      setDraft('');
      if (state.status === 'ready' && state.nextCursor) {
        // 뒤 페이지가 남아 있으면 순서가 어긋나므로 목록에 붙이지 않음
        setMessage('댓글을 등록했습니다. "댓글 더 보기"로 확인할 수 있습니다.');
      } else {
        setState((prev) =>
          prev.status === 'ready'
            ? { ...prev, items: [...prev.items, created] }
            : prev,
        );
      }
    } catch (error) {
      if (error instanceof ApiError && error.code === 'COMMENTS_DISABLED') {
        setBlocked(true);
      } else if (isNotFound(error)) {
        setPostError('삭제되었거나 없는 글입니다.');
      } else {
        setPostError(boardErrorMessage(error, '댓글을 등록하지 못했습니다.'));
      }
    } finally {
      setPosting(false);
    }
  };

  const remove = async (commentId: string) => {
    setDeletingId(commentId);
    setMessage(null);
    try {
      await boardApi.deleteComment(commentId);
    } catch (error) {
      // 이미 지워진 댓글(404)은 목록에서만 치움
      if (!isNotFound(error)) {
        setMessage(boardErrorMessage(error, '댓글을 삭제하지 못했습니다.'));
        setDeletingId(null);
        return;
      }
    }
    setState((prev) =>
      prev.status === 'ready'
        ? { ...prev, items: prev.items.filter((c) => c.id !== commentId) }
        : prev,
    );
    setDeletingId(null);
  };

  const canWrite = commentsEnabled && !blocked;

  return (
    <section className="board-card" aria-label="댓글">
      <h2>댓글</h2>

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={retry} />
      )}
      {state.status === 'ready' && (
        <>
          {state.items.length === 0 && canWrite && (
            <p className="board-muted">아직 댓글이 없습니다.</p>
          )}
          {state.items.map((comment) => (
            <div key={comment.id} className="board-comment">
              <div className="board-comment__head">
                <span>
                  <strong>
                    {authorLabel(comment.authorName, comment.authorRole)}
                  </strong>{' '}
                  <span className="board-muted">
                    {formatDateTime(comment.createdAt)}
                  </span>
                </span>
                {(comment.mine || isAdmin) && (
                  <ConfirmButton
                    label="삭제"
                    ariaLabel={`댓글 삭제 (${authorLabel(comment.authorName, comment.authorRole)})`}
                    warning="이 댓글을 삭제할까요?"
                    confirmLabel="삭제"
                    pending={deletingId === comment.id}
                    onConfirm={() => void remove(comment.id)}
                  />
                )}
              </div>
              <p className="board-comment__body">{comment.content}</p>
            </div>
          ))}
          {state.nextCursor && (
            <SubmitButton
              type="button"
              className="button"
              pending={moreLoading}
              pendingText="불러오는 중…"
              onClick={() => void loadMore()}
            >
              댓글 더 보기
            </SubmitButton>
          )}
        </>
      )}

      {message && (
        <p className="board-muted" role="status">
          {message}
        </p>
      )}

      {canWrite ? (
        <form
          className="board-comment-form"
          onSubmit={(event) => void submit(event)}
          noValidate
        >
          <label className="board-form__field">
            <span className="board-form__label">댓글 쓰기</span>
            <textarea
              className="board-form__input"
              rows={3}
              value={draft}
              maxLength={COMMENT_MAX}
              aria-invalid={postError ? true : undefined}
              onChange={(event) => setDraft(event.target.value)}
            />
            <span className="board-form__count">
              {draft.length}/{COMMENT_MAX} 자
            </span>
          </label>
          {postError && (
            <p className="board-form__error" role="alert">
              {postError}
            </p>
          )}
          <div className="board-actions board-actions--end">
            <SubmitButton pending={posting} pendingText="등록 중…">
              댓글 등록
            </SubmitButton>
          </div>
        </form>
      ) : (
        <p className="board-muted board-comment-closed" role="status">
          이 글에는 댓글을 쓸 수 없습니다.
        </p>
      )}
    </section>
  );
}
