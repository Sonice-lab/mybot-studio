// C18 공지 목록 (#227, F-BRD-001, API-10-01)
import { paths } from '../../app/router/paths';
import { PostListView } from '../../features/board/PostListView';
import '../../features/board/board.css';

export function C18NoticeListPage() {
  return (
    <section className="board-page">
      <PostListView detailPath={paths.C18_DETAIL} />
    </section>
  );
}
