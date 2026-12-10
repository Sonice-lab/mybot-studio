// 방문자 위젯 loader (API-06-11, #30) — 고객 사이트에 붙는 스크립트
// 설치: <script src="{서버 주소}/widget/loader.js" data-public-id="{publicId}" async></script>
// 1) 버튼 표시 2) 처음 누를 때 iframe 생성 3) iframe의 ready에 init으로 응답
//    → 위젯 화면은 init 메시지의 event.origin(브라우저가 채움)을 parentOrigin으로 사용
// 고객 사이트 스타일과 섞이지 않게 클래스 없이 인라인 스타일만 사용
(function () {
  'use strict';

  var script = document.currentScript;
  if (!script) return;
  var publicId = script.getAttribute('data-public-id');
  if (!publicId) {
    console.warn('[ragdesk] data-public-id가 없어 챗봇을 표시하지 않습니다.');
    return;
  }

  // 같은 챗봇 스크립트를 두 번 붙여도 버튼은 하나만
  var loaded = (window.__ragdeskWidgets = window.__ragdeskWidgets || {});
  if (loaded[publicId]) return;
  loaded[publicId] = true;

  var widgetOrigin = new URL(script.src).origin;
  var frameUrl = widgetOrigin + '/widget/' + encodeURIComponent(publicId);
  var Z_INDEX = '2147483000';
  var iframe = null;
  var open = false;

  var button = document.createElement('button');
  button.type = 'button';
  button.textContent = '채팅';
  button.setAttribute('aria-label', '챗봇 열기');
  button.setAttribute('aria-expanded', 'false');
  setStyle(button, {
    position: 'fixed', right: '24px', bottom: '24px', zIndex: Z_INDEX,
    padding: '12px 20px', border: '0', borderRadius: '24px',
    background: '#08060d', color: '#fff', font: '600 15px system-ui, sans-serif',
    cursor: 'pointer', boxShadow: '0 4px 12px rgba(0,0,0,0.2)'
  });

  button.addEventListener('click', function () {
    if (!iframe) iframe = createFrame();
    open = !open;
    iframe.style.display = open ? 'block' : 'none';
    button.textContent = open ? '닫기' : '채팅';
    button.setAttribute('aria-label', open ? '챗봇 닫기' : '챗봇 열기');
    button.setAttribute('aria-expanded', String(open));
  });

  // iframe이 준비됐다고 알리면 응답. 새로고침 때마다 다시 오므로 매번 응답
  window.addEventListener('message', function (event) {
    if (!iframe || event.source !== iframe.contentWindow) return; // 우리 iframe이 보낸 것만
    if (event.origin !== widgetOrigin) return;                    // 위젯 서버 주소에서 온 것만
    if (!event.data || event.data.type !== 'ragdesk:ready') return;
    iframe.contentWindow.postMessage({ type: 'ragdesk:init' }, widgetOrigin); // 받는 쪽 주소를 지정
  });

  function createFrame() {
    var frame = document.createElement('iframe');
    frame.src = frameUrl;
    frame.title = '챗봇';
    setStyle(frame, {
      position: 'fixed', right: '24px', bottom: '88px', zIndex: Z_INDEX,
      width: '360px', height: '560px',
      maxWidth: 'calc(100vw - 48px)', maxHeight: 'calc(100vh - 112px)',
      border: '0', borderRadius: '12px', background: '#fff',
      boxShadow: '0 8px 24px rgba(0,0,0,0.2)', display: 'none'
    });
    document.body.appendChild(frame);
    return frame;
  }

  function setStyle(el, styles) {
    for (var key in styles) el.style[key] = styles[key];
  }

  if (document.body) {
    document.body.appendChild(button);
  } else {
    document.addEventListener('DOMContentLoaded', function () {
      document.body.appendChild(button);
    });
  }
})();
