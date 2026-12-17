// 방문자 위젯 loader (API-06-11, #30) — 고객 사이트에 붙는 스크립트
// 설치: <script src="{서버 주소}/widget/loader.js" data-public-id="{publicId}" async></script>
// 순서: 1) 숨긴 iframe을 미리 만듦 2) iframe이 ragdesk:ready를 보내면 그때 버튼 표시
//       3) 처음 열 때 ragdesk:init 전송 → 위젯 화면이 init의 event.origin을 parentOrigin으로 세션 발급
// - 미허용 사이트는 CSP(frame-ancestors)가 iframe을 막아 ready가 오지 않음 → 버튼을 보여 주지 않음
// - 세션 발급은 처음 열 때만(init) → 페이지만 보는 방문자는 발급 제한을 쓰지 않음
// - 닫기: 버튼, 부모 페이지의 Esc, 위젯이 보내는 ragdesk:close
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

  // 한 페이지에 챗봇은 하나만 (설치 코드를 두 번 붙이거나 다른 챗봇 코드를 더 붙여도 버튼 1개)
  if (window.__ragdeskWidget) {
    if (window.__ragdeskWidget !== publicId) {
      console.warn('[ragdesk] 한 페이지에는 챗봇 하나만 설치할 수 있습니다. 뒤의 설치 코드는 무시합니다.');
    }
    return;
  }
  window.__ragdeskWidget = publicId;

  var widgetOrigin = new URL(script.src).origin;
  var frameUrl = widgetOrigin + '/widget/' + encodeURIComponent(publicId);
  var Z_INDEX = '2147483000';
  var READY_TIMEOUT_MS = 10000;

  var iframe = null;
  var button = null;
  var ready = false;      // 위젯 화면이 떴는지 (미허용 사이트면 끝까지 false)
  var requested = false;  // 방문자가 한 번이라도 열었는지 (그때부터 init을 보냄)
  var open = false;

  function start() {
    iframe = createFrame();
    button = createButton();
    document.body.appendChild(iframe);

    // 정해진 시간 안에 ready가 없으면 허용되지 않은 사이트이거나 연결 실패 → 숨긴 iframe도 치움
    setTimeout(function () {
      if (ready) return;
      console.warn('[ragdesk] 챗봇 화면을 불러오지 못했습니다. 허용된 사이트 주소인지 확인해 주세요.');
      if (iframe && iframe.parentNode) iframe.parentNode.removeChild(iframe);
      iframe = null;
    }, READY_TIMEOUT_MS);
  }

  window.addEventListener('message', function (event) {
    if (!iframe || event.source !== iframe.contentWindow) return; // 우리 iframe이 보낸 것만
    if (event.origin !== widgetOrigin) return;                    // 위젯 서버 주소에서 온 것만
    var type = event.data && event.data.type;

    if (type === 'ragdesk:ready') {
      ready = true;
      if (!button.parentNode) document.body.appendChild(button); // 처음 ready일 때 버튼 표시
      if (requested) sendInit(); // 위젯이 새로 고쳐져 다시 ready가 오면 연결도 다시
    } else if (type === 'ragdesk:close') {
      setOpen(false, true);
    }
  });

  // 부모 페이지에서 Esc → 닫기 (위젯 안의 Esc는 위젯이 ragdesk:close로 알려 줌)
  document.addEventListener('keydown', function (event) {
    if (open && event.key === 'Escape') setOpen(false, true);
  });

  function setOpen(next, returnFocus) {
    if (!ready || next === open) return;
    open = next;
    iframe.style.display = open ? 'block' : 'none';
    button.textContent = open ? '닫기' : '채팅';
    button.setAttribute('aria-label', open ? '챗봇 닫기' : '챗봇 열기');
    button.setAttribute('aria-expanded', String(open));

    if (open) {
      if (!requested) {
        requested = true;
        sendInit(); // 처음 열 때만 세션 발급 시작
      }
      iframe.focus(); // 다시 열 때도 키보드 포커스를 위젯 안으로
      iframe.contentWindow.postMessage({ type: 'ragdesk:open' }, widgetOrigin); // 위젯이 입력창에 포커스(선택)
    } else if (returnFocus) {
      button.focus(); // Esc·위젯 닫기로 닫았으면 포커스를 버튼으로 되돌림
    }
  }

  function sendInit() {
    iframe.contentWindow.postMessage({ type: 'ragdesk:init' }, widgetOrigin); // 받는 쪽 주소를 지정
  }

  function createButton() {
    var el = document.createElement('button');
    el.type = 'button';
    el.textContent = '채팅';
    el.setAttribute('aria-label', '챗봇 열기');
    el.setAttribute('aria-expanded', 'false');
    setStyle(el, {
      position: 'fixed', right: '24px', bottom: '24px', zIndex: Z_INDEX,
      padding: '12px 20px', border: '0', borderRadius: '24px',
      background: '#08060d', color: '#fff', font: '600 15px system-ui, sans-serif',
      cursor: 'pointer', boxShadow: '0 4px 12px rgba(0,0,0,0.2)'
    });
    el.addEventListener('click', function () {
      setOpen(!open, false);
    });
    return el;
  }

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
    return frame;
  }

  function setStyle(el, styles) {
    for (var key in styles) el.style[key] = styles[key];
  }

  if (document.body) {
    start();
  } else {
    document.addEventListener('DOMContentLoaded', start);
  }
})();
