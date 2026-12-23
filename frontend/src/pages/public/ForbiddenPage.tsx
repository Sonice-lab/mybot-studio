// 접근 불가: 역할이 다른 화면에 들어왔거나 이용할 수 없는 계정(/me 403)
import { Link } from 'react-router';
import { homePath, paths } from '../../app/router/paths';
import { useAuth } from '../../app/providers/useAuth';
import { useLogout } from '../../app/router/useLogout';

export function ForbiddenPage() {
  const { me } = useAuth();
  const logout = useLogout();
  return (
    <section className="state-view">
      <h1>접근할 수 없는 화면입니다</h1>
      <p>권한이 없거나, 탈퇴했거나 이용이 제한된 계정입니다.</p>
      <p>
        {me ? (
          <Link to={homePath(me.role)}>첫 화면으로</Link>
        ) : (
          <Link to={paths.P02}>로그인 화면으로</Link>
        )}
      </p>
      <button type="button" className="button" onClick={() => void logout()}>
        로그아웃
      </button>
    </section>
  );
}
