// O16 공지 목록 (#227, F-BRD-001·002, API-10-01)
// 새 공지 → O17. 작성·수정·삭제 뒤 돌아오면 결과 안내를 한 번 보여 줌 (location.state.notice)
import { Link, useLocation } from 'react-router';
import { paths } from '../../app/router/paths';
import { PostListView } from '../../features/board/PostListView';
import '../../features/board/board.css';

export function O16NoticeListPage() {
  const location = useLocation();
  const notice = (location.state as { notice?: string } | null)?.notice;
  return (
    <section className="board-page">
      <header className="board-page__header">
        <h1>공지</h1>
        <Link className="button button--primary" to={paths.O17_NEW}>
          새 공지
        </Link>
      </header>
      {notice && (
        <p className="board-muted" role="status">
          {notice}
        </p>
      )}
      <PostListView detailPath={paths.O16_DETAIL} isAdmin />
    </section>
  );
}
