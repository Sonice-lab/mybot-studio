// 없는 주소
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';

export function NotFoundPage() {
  return (
    <section className="state-view">
      <h1>페이지를 찾을 수 없습니다</h1>
      <Link to={paths.P01}>처음으로</Link>
    </section>
  );
}
