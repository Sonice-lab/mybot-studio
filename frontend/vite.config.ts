import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    // 개발 서버(5173)로 온 요청 중 아래 경로만 백엔드(8080)로 전달 → 같은 주소로 요청해 CORS 설정 불필요
    proxy: {
      '/api': 'http://localhost:8080',
      '/ws': { target: 'ws://localhost:8080', ws: true },
      // 구글 로그인 시작·콜백 (#10). Host를 5173 그대로 넘겨야 redirect_uri가 5173으로 만들어짐
      // 문자열 축약형은 changeOrigin이 자동으로 켜지므로 객체형으로 false를 명시
      '/oauth2': { target: 'http://localhost:8080', changeOrigin: false },
      '/login/oauth2': { target: 'http://localhost:8080', changeOrigin: false },
    },
  },
});
