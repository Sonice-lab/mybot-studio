// 공지 상세 + 댓글 (C18·O16 공용, API-10-02)
// 운영자(isAdmin)에게만 수정·삭제 버튼을 보임 (권한은 서버가 다시 검증)
// 제목 옆에 작성일·(수정 일시)·댓글 허용 여부를 붙여 보임 (고객·운영자 모두)
// 삭제되었거나 없는 글은 접근 불가 안내 (404)
import { useCallback, useState } from 'react';
import { generatePath, Link, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { boardApi } from './boardApi';
import { boardErrorMessage, formatDateTime } from './boardFormat';
import { CommentSection } from './CommentSection';
import { ConfirmButton } from './ConfirmButton';

interface PostDetailViewProps {
  postId: string;
  listPath: string;
  isAdmin: boolean;
}

export function PostDetailView({
                                 postId,
                                 listPath,
                                 isAdmin,
                               }: PostDetailViewProps) {
  const navigate = useNavigate();
  const load = useCallback(() => boardApi.getPost(postId), [postId]);
  const { state, reload } = useLoad(load, '공지를 불러오지 못했습니다.');
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  if (state.status === 'loading') return <LoadingView />;
  if (state.status === 'error') {
    if (state.httpStatus === 404) {
      return (
        <div className="state-view" role="alert">
          <p>삭제되었거나 없는 글입니다.</p>
          <Link className="button" to={listPath}>
            목록으로
          </Link>
        </div>
      );
    }
    return <ErrorView message={state.message} onRetry={reload} />;
  }

  const post = state.data;

  const remove = async () => {
    setDeleting(true);
    setDeleteError(null);
    try {
      await boardApi.deletePost(post.id);
      navigate(listPath, { state: { notice: '공지를 삭제했습니다.' } });
    } catch (error) {
      setDeleteError(boardErrorMessage(error, '공지를 삭제하지 못했습니다.'));
      setDeleting(false);
    }
  };

  return (
    <>
      <header className="board-page__header">
        <h1 className="board-post__title">{post.title}</h1>
        <div className="board-toolbar">
          <Link className="button" to={listPath}>
            목록으로
          </Link>
          {isAdmin && (
            <>
              <Link
                className="button"
                to={generatePath(paths.O17_EDIT, { postId: post.id })}
              >
                수정
              </Link>
              <ConfirmButton
                label="삭제"
                ariaLabel="공지 삭제"
                warning="이 공지를 삭제할까요? 되돌릴 수 없습니다."
                confirmLabel="삭제"
                pending={deleting}
                onConfirm={() => void remove()}
              />
            </>
          )}
        </div>
      </header>
      {deleteError && (
        <p className="board-error board-error--end" role="alert">
          {deleteError}
        </p>
      )}

      <article className="board-card board-post">
        <header className="board-post__head">
          <div className="board-muted board-post__meta">
            {formatDateTime(post.createdAt)}
            {post.updatedAt !== post.createdAt &&
              ` (수정 일시 ${formatDateTime(post.updatedAt)})`}
            {` · ${post.commentsEnabled ? '댓글 허용' : '댓글 비허용'}`}
          </div>
        </header>
        <p className="board-text">{post.content}</p>
      </article>

      <CommentSection
        key={post.id}
        postId={post.id}
        commentsEnabled={post.commentsEnabled}
        isAdmin={isAdmin}
      />
    </>
  );
}
