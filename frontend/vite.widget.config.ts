import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// 방문자 위젯 별도 빌드 (#50) — 관리 앱 빌드 뒤에 실행: vite build -c vite.widget.config.ts
// 백엔드 iframe HTML(WidgetFramePage)이 고정 이름 /widget-assets/widget-frame.js·.css를 부름
// 운영은 Nginx, 로컬은 Spring(WidgetLocalAssetsConfig)이 dist/widget-assets/를 서빙
export default defineConfig({
  plugins: [react()],
  publicDir: false, // public/(파비콘 등)은 관리 앱 것이라 복사하지 않음
  build: {
    outDir: 'dist/widget-assets',
    emptyOutDir: true, // dist/widget-assets/만 비움 (관리 앱 결과물은 그대로)
    rollupOptions: {
      input: 'src/widget/main.tsx',
      output: {
        entryFileNames: 'widget-frame.js',
        chunkFileNames: 'widget-[name].js',
        assetFileNames: (asset) =>
          asset.names.some((n) => n.endsWith('.css')) ? 'widget-frame.css' : '[name][extname]',
      },
    },
  },
});
