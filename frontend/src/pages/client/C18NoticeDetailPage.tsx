// C18 공지 상세·댓글 (#227, F-BRD-001·003, API-10-02·06·07·08)
import { useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { PostDetailView } from '../../features/board/PostDetailView';
import '../../features/board/board.css';

export function C18NoticeDetailPage() {
  const { postId = '' } = useParams();
  return (
    <section className="board-page">
      <PostDetailView
        key={postId}
        postId={postId}
        listPath={paths.C18}
        isAdmin={false}
      />
    </section>
  );
}
