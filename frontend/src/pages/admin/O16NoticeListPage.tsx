// O16 공지 목록 (#227, F-BRD-001·002, API-10-01)
// 새 공지 → O17. 작성·수정·삭제 뒤 돌아오면 결과 안내를 한 번 보여 줌 (location.state.notice)
import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { PostListView } from '../../features/board/PostListView';
import '../../features/board/board.css';

export function O16NoticeListPage() {
  const location = useLocation();
  const navigate = useNavigate();
  // 안내는 한 번만: 값을 따로 쥐고, 이동 기록(state)에서는 지워 새로고침 때 다시 뜨지 않게 함
  const [notice] = useState(
    () => (location.state as { notice?: string } | null)?.notice,
  );
  useEffect(() => {
    // 목록 주소의 ?page=, ?q=는 그대로 둠
    if (notice) {
      navigate(`${location.pathname}${location.search}`, { replace: true, state: null });
    }
  }, [notice, navigate, location.pathname, location.search]);
  return (
    <section className="board-page">
      <header className="board-page__header">
        <h1>공지</h1>
        <Link className="board-page__create" to={paths.O17_NEW}>
          + 새 공지 작성
        </Link>
      </header>
      <PostListView detailPath={paths.O16_DETAIL} isAdmin notice={notice} />
    </section>
  );
}
