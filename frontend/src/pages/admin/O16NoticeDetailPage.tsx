// O16 공지 상세·댓글 관리 (#227, F-BRD-002·003·004, API-10-02·05·06·07·08)
// 운영자: 수정·삭제 버튼, 모든 댓글 삭제 가능, 댓글 허용 상태 표시
import { useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { PostDetailView } from '../../features/board/PostDetailView';
import '../../features/board/board.css';

export function O16NoticeDetailPage() {
  const { postId = '' } = useParams();
  return (
    <section className="board-page">
      <PostDetailView
        key={postId}
        postId={postId}
        listPath={paths.O16}
        isAdmin
      />
    </section>
  );
}
