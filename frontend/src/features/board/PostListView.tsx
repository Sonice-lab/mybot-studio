// 공지 목록 (C18·O16 공용). 최신순 30건, 이전·다음 페이지 (API-10-01, 커서 방식)
// 운영자(isAdmin)는 목록에서 바로 삭제할 수 있음 (확인 창을 한 번 거침)
// 커서는 "다음 페이지"만 줌 → 지나온 커서를 쌓아 두었다가 "이전 페이지"에서 되돌림
import { useCallback, useState } from 'react';
import { generatePath, Link } from 'react-router';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { boardApi } from './boardApi';
import { boardErrorMessage, formatDate } from './boardFormat';
import { ConfirmButton } from './ConfirmButton';

interface PostListViewProps {
  detailPath: string; // 예) paths.C18_DETAIL ( :postId 포함 )
  isAdmin?: boolean;
  notice?: string; // 다른 화면(작성·수정·상세 삭제)에서 넘어온 결과 안내
}

export function PostListView({
                               detailPath,
                               isAdmin = false,
                               notice,
                             }: PostListViewProps) {
  // 방문한 페이지의 커서. 첫 페이지는 null
  const [cursors, setCursors] = useState<(string | null)[]>([null]);
  const cursor = cursors[cursors.length - 1];

  const load = useCallback(() => boardApi.listPosts(cursor), [cursor]);
  const { state, reload, refresh } = useLoad(
    load,
    '공지 목록을 불러오지 못했습니다.',
  );
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [deleteMessage, setDeleteMessage] = useState<string | null>(null);

  const remove = async (postId: string, isOnlyItem: boolean) => {
    setDeletingId(postId);
    setDeleteMessage(null);
    try {
      await boardApi.deletePost(postId);
      // 마지막 남은 글을 지웠고 이전 페이지가 있으면 이전 페이지로
      if (isOnlyItem && cursors.length > 1) {
        setCursors((prev) => prev.slice(0, -1));
      } else {
        refresh();
      }
      setDeleteMessage('공지를 삭제했습니다.');
    } catch (error) {
      // 이미 지워진 글(404)은 목록만 새로 불러옴
      setDeleteMessage(boardErrorMessage(error, '공지를 삭제하지 못했습니다.'));
      reload();
    } finally {
      setDeletingId(null);
    }
  };

  if (state.status === 'loading') return <LoadingView />;
  if (state.status === 'error') {
    return <ErrorView message={state.message} onRetry={reload} />;
  }

  const { items, nextCursor } = state.data;
  const hasPrev = cursors.length > 1;

  // 결과 안내는 한 번에 하나만. 방금 한 삭제 결과가 넘어온 안내를 대체함
  // 마지막 한 건을 지워 목록이 비어도 사라지지 않게 빈 화면에도 같이 보여 줌
  const message = deleteMessage ?? notice;
  const noticeView = message && (
    <p className="board-notice" role="status">
      {message}
    </p>
  );

  if (items.length === 0 && !hasPrev) {
    return (
      <>
        {noticeView}
        <EmptyView message="등록된 공지가 없습니다." />
      </>
    );
  }

  return (
    <>
      {noticeView}
      <ul className="board-list">
        {items.map((post) => (
          <li key={post.id} className="board-list__row">
            <Link
              className="board-list__item"
              to={generatePath(detailPath, { postId: post.id })}
            >
              <span className="board-list__title">{post.title}</span>
              <span className="board-list__meta">
                {formatDate(post.createdAt)} · 댓글 {post.commentCount}
              </span>
            </Link>
            {isAdmin && (
              <ConfirmButton
                label="삭제"
                ariaLabel={`공지 삭제 (${post.title})`}
                warning="이 공지를 삭제할까요? 되돌릴 수 없습니다."
                confirmLabel="삭제"
                pending={deletingId === post.id}
                onConfirm={() => void remove(post.id, items.length === 1)}
              />
            )}
          </li>
        ))}
      </ul>
      {(hasPrev || nextCursor) && (
        <div className="board-pager">
          <button
            type="button"
            className="button"
            disabled={!hasPrev}
            onClick={() => setCursors((prev) => prev.slice(0, -1))}
          >
            이전 페이지
          </button>
          <span className="board-muted">{cursors.length} 페이지</span>
          <button
            type="button"
            className="button"
            disabled={!nextCursor}
            onClick={() =>
              nextCursor && setCursors((prev) => [...prev, nextCursor])
            }
          >
            다음 페이지
          </button>
        </div>
      )}
    </>
  );
}
