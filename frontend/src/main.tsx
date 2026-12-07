import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import './index.css';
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
