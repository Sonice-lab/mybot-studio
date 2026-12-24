// P02 공통 Google 로그인 (#10)
// 로그인 실패·거절 시 서버가 /login?error=failed|blocked|email 로 보냄 (백엔드 account/auth/LoginRedirects)
// URL 값을 그대로 출력하지 않고 정해 둔 문구만 보여 줌 (주소 조작으로 가짜 안내를 띄우지 못하게)
// 화면은 가운데 카드 하나 (로고·안내·로그인 버튼). 오류와 로그아웃 안내는 버튼 위에 표시
// 로그아웃 이유(탈퇴 완료, 세션 종료)는 logoutNotice에 남은 값으로 한 번만 안내
// Google 로그인 시작 주소는 API-02-01 (GET /oauth2/authorization/google, /api/v1 아님)
import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router';
import {
  clearLogoutReason,
  readLogoutReason,
  type LogoutReason,
} from '../../shared/api/logoutNotice';
import { GoogleMark } from '../../shared/ui/GoogleMark';
import { DevLoginPanel } from './DevLoginPanel';
import './P02LoginPage.css';

const ERROR_MESSAGES: Record<string, string> = {
  // 서버는 탈퇴·비활성 계정을 구분하지 않고 blocked로 보냄
  blocked:
    '탈퇴했거나 이용이 제한된 계정입니다. 자세한 내용은 운영팀에 문의해 주세요.',
  email:
    'Google 계정의 이메일 인증이 필요합니다. 인증을 마친 뒤 다시 로그인해 주세요.',
  failed: '로그인하지 못했습니다. 잠시 후 다시 시도해 주세요.',
};

const LOGOUT_MESSAGES: Record<LogoutReason, string> = {
  withdrawn: '탈퇴가 완료되었습니다. 그동안 이용해 주셔서 감사합니다.',
  'session-ended':
    '로그인이 끝나 로그아웃되었습니다. 다른 곳에서 로그인했거나 로그인 시간이 지났을 수 있습니다. 다시 로그인해 주세요.',
};

export function P02LoginPage() {
  const [searchParams] = useSearchParams();
  // 읽기와 지우기를 나눔 (개발 모드에서 초기값 함수가 두 번 불려도 안내가 사라지지 않게)
  const [logoutReason] = useState(readLogoutReason);
  useEffect(() => {
    clearLogoutReason();
  }, []);
  const error = searchParams.get('error');
  // 모르는 값이면 일반 실패 문구
  const message =
    error === null ? null : (ERROR_MESSAGES[error] ?? ERROR_MESSAGES.failed);

  return (
    <section className="login-page">
      <div className="login-card">
        <img src="/mybot-logo.png" alt="" className="login-card__logo" />
        <div>
          <h1>MyBot Studio 로그인</h1>
          <p className="login-card__sub">
            Google 계정으로 간편하게 시작하고
            <br />
            우리 일터 맞춤 챗봇을 관리하세요.
          </p>
        </div>
        {logoutReason && !message && (
          <p role="status" className="login-card__message">
            {LOGOUT_MESSAGES[logoutReason]}
          </p>
        )}
        {message && (
          <p role="alert" className="login-card__message">
            {message}
          </p>
        )}
        <a className="login-card__button" href="/oauth2/authorization/google">
          <GoogleMark />
          Google 계정으로 계속하기
        </a>
      </div>
      <DevLoginPanel />
    </section>
  );
}
