// 공지 목록 (C18·O16 공용). 최신순 30건, 이전·다음 페이지 (API-10-01, 커서 방식)
// 커서는 "다음 페이지"만 줌 → 지나온 커서를 쌓아 두었다가 "이전 페이지"에서 되돌림
import { useCallback, useState } from 'react';
import { generatePath, Link } from 'react-router';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { boardApi } from './boardApi';
import { formatDate } from './boardFormat';

interface PostListViewProps {
  detailPath: string; // 예) paths.C18_DETAIL ( :postId 포함 )
}

export function PostListView({ detailPath }: PostListViewProps) {
  // 방문한 페이지의 커서. 첫 페이지는 null
  const [cursors, setCursors] = useState<(string | null)[]>([null]);
  const cursor = cursors[cursors.length - 1];

  const load = useCallback(() => boardApi.listPosts(cursor), [cursor]);
  const { state, reload } = useLoad(load, '공지 목록을 불러오지 못했습니다.');

  if (state.status === 'loading') return <LoadingView />;
  if (state.status === 'error') {
    return <ErrorView message={state.message} onRetry={reload} />;
  }

  const { items, nextCursor } = state.data;
  const hasPrev = cursors.length > 1;

  if (items.length === 0 && !hasPrev) {
    return <EmptyView message="등록된 공지가 없습니다." />;
  }

  return (
    <>
      <ul className="board-list">
        {items.map((post) => (
          <li key={post.id}>
            <Link
              className="board-list__item"
              to={generatePath(detailPath, { postId: post.id })}
            >
              <div className="board-list__title">{post.title}</div>
              <div className="board-list__meta">
                {formatDate(post.createdAt)} · 댓글 {post.commentCount}
              </div>
            </Link>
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
