import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '../shared/styles/tokens.css';
import './widget.css';
import { WidgetFrame } from './frame/WidgetFrame';

// 방문자 위젯 진입점 (#50). 관리 앱(src/main.tsx)과 별도 빌드 → dist/widget-assets/widget-frame.js
// iframe HTML(백엔드 WidgetFramePage)이 <div id="root" data-public-id="...">를 줌. 관리 화면 로그인·라우터 사용 안 함
const root = document.getElementById('root')!;

createRoot(root).render(
  <StrictMode>
    <WidgetFrame publicId={root.dataset.publicId ?? ''} />
  </StrictMode>,
);
