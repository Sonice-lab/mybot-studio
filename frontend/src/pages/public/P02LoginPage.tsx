// P02 공통 Google 로그인 — 화면은 #10(구글 로그인)에서 채움
// Google 로그인 시작 주소는 API-02-01 (GET /oauth2/authorization/google, /api/v1 아님)
import { PlaceholderPage } from '../../shared/ui/PlaceholderPage';
import { DevLoginPanel } from './DevLoginPanel';

export function P02LoginPage() {
  return (
    <>
      <PlaceholderPage screenId="P02" title="로그인" issue="#10" />
      <a className="button" href="/oauth2/authorization/google">
        Google로 로그인 (#10 이후 동작)
      </a>
      <DevLoginPanel />
    </>
  );
}
