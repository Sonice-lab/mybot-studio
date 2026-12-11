// 개발용 로그인 버튼 (구글 로그인 #10 전까지, 개발 모드에서만 보임)
// #26 로컬 시드 회원 사용 → 백엔드를 backend (local)로 실행해야 함
// #10에서 진짜 로그인 화면을 만들 때 이 패널은 P02에서 빼거나 개발 모드 전용으로 유지
import { useAuth } from '../../app/providers/useAuth';
import { setDevUser, type DevUser } from '../../shared/api/devAuth';

const DEV_USERS: { label: string; user: DevUser }[] = [
  { label: '개발고객1 (ID 1)', user: { id: '1', role: 'CLIENT' } },
  { label: '개발운영자1 (ID 3)', user: { id: '3', role: 'ADMIN' } },
  {
    label: '신규고객 · 필수정보 미입력 (ID 5)',
    user: { id: '5', role: 'CLIENT' },
  },
];

export function DevLoginPanel() {
  const { reloadMe } = useAuth();

  if (!import.meta.env.DEV) return null;

  const login = (user: DevUser) => {
    setDevUser(user);
    void reloadMe(); // 로그인되면 PublicOnly가 역할별 첫 화면으로 보냄
  };

  return (
    <section className="dev-login" aria-label="개발용 로그인">
      <strong>개발용 로그인</strong> <small>(개발 모드에서만 보임)</small>
      <div className="dev-login__buttons">
        {DEV_USERS.map(({ label, user }) => (
          <button
            key={user.id}
            type="button"
            className="button"
            onClick={() => login(user)}
          >
            {label}
          </button>
        ))}
      </div>
    </section>
  );
}
