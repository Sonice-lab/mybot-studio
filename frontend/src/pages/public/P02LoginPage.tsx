// P02 공통 Google 로그인 (#10)
// 로그인 실패·거절 시 서버가 /login?error=failed|blocked|email 로 보냄 (백엔드 account/auth/LoginRedirects)
// URL 값을 그대로 출력하지 않고 정해 둔 문구만 보여 줌 (주소 조작으로 가짜 안내를 띄우지 못하게)
// 화면 디자인은 기본 범위 완료 후 확장 작업 — 지금은 시연에 필요한 안내와 로그인 버튼만
// Google 로그인 시작 주소는 API-02-01 (GET /oauth2/authorization/google, /api/v1 아님)
import { useSearchParams } from 'react-router';
import { DevLoginPanel } from './DevLoginPanel';

const ERROR_MESSAGES: Record<string, string> = {
  blocked: '이용이 제한된 계정입니다. 자세한 내용은 운영팀에 문의해 주세요.',
  email:
    'Google 계정의 이메일 인증이 필요합니다. 인증을 마친 뒤 다시 로그인해 주세요.',
  failed: '로그인하지 못했습니다. 잠시 후 다시 시도해 주세요.',
};

export function P02LoginPage() {
  const [searchParams] = useSearchParams();
  const error = searchParams.get('error');
  // 모르는 값이면 일반 실패 문구
  const message =
    error === null ? null : (ERROR_MESSAGES[error] ?? ERROR_MESSAGES.failed);

  return (
    <section className="state-view">
      <h1>로그인</h1>
      {message && <p role="alert">{message}</p>}
      <a className="button button--primary" href="/oauth2/authorization/google">
        Google로 로그인
      </a>
      <DevLoginPanel />
    </section>
  );
}
