// 없는 주소
import { Link } from 'react-router';
import { paths } from '../../app/router/paths';
import './NotFoundPage.css';

export function NotFoundPage() {
  return (
    <section className="not-found-page">
      <h1>페이지를 찾을 수 없습니다</h1>
      <Link to={paths.P01}>메인 페이지로</Link>
    </section>
  );
}
