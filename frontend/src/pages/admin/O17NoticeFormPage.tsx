// O17 공지 작성·수정 (#227, F-BRD-002·004, API-10-03·04)
// /admin/notices/new → 작성, /admin/notices/:postId/edit → 수정
import { useParams } from 'react-router';
import { PostForm } from '../../features/board/PostForm';
import '../../features/board/board.css';

export function O17NoticeFormPage() {
  const { postId } = useParams();
  return (
    <section className="board-page">
      <header className="board-page__header">
        <h1>{postId ? '공지 수정' : '새 공지'}</h1>
      </header>
      <PostForm key={postId ?? 'new'} postId={postId} />
    </section>
  );
}
