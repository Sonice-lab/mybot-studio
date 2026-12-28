import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
// 시안의 글꼴 (#25): 영문·숫자 Plus Jakarta Sans, 한글 Pretendard — 직접 내려받아 같은 주소에서 제공 (외부 사이트 요청 없음)
import '@fontsource-variable/plus-jakarta-sans';
import 'pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css';
import './index.css';
import './shared/styles/fonts.css';
import './shared/styles/accountAndRefund.css';
import { AuthProvider } from './app/providers/AuthProvider';
import { AppRouter } from './app/router/routes';

// 로그인 정보(AuthProvider)가 라우터 바깥을 감싸고, 라우터가 주소별로 가드 → 레이아웃 → 화면을 보여 줌
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AuthProvider>
      <AppRouter />
    </AuthProvider>
  </StrictMode>,
);
