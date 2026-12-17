import { type CSSProperties, useEffect, useRef } from 'react';
import { MessageList } from '../components/MessageList';
import { QuestionForm, type QuestionFormHandle } from '../components/QuestionForm';
import { useWidgetChat } from '../hooks/useWidgetChat';

const HEX_COLOR = /^#[0-9a-fA-F]{6}$/;

// iframe은 loader만 닫을 수 있어 부탁만 함. 담긴 정보가 없어 '*', 출처 검사는 받는 loader가 함
const requestClose = () => window.parent.postMessage({ type: 'ragdesk:close' }, '*');

// iframe 안 위젯 화면. 부모 페이지와의 약속은 백엔드 loader.js(#30)와 같음:
// 1) 화면이 ragdesk:ready를 보냄 2) loader가 ragdesk:init으로 답함 3) init의 event.origin을 parentOrigin으로 세션 발급
export function WidgetFrame({ publicId }: { publicId: string }) {
  const { session, messages, sending, connect, send, retry, reset } = useWidgetChat(publicId);
  const formRef = useRef<QuestionFormHandle>(null);

  useEffect(() => {
    if (window.parent === window) return; // 설치 코드 없이 직접 연 경우 → 연결 안 함 (아래 안내)
    let initialized = false;
    const onMessage = (event: MessageEvent) => {
      if (event.source !== window.parent) return; // 부모 페이지가 보낸 것만
      if (event.data?.type !== 'ragdesk:init' || initialized) return; // 정해진 메시지, 처음 한 번만
      initialized = true;
      void connect(event.origin); // 브라우저가 채운 값이라 부모가 위조할 수 없음
    };
    // init을 받을 때까지 리스너 유지 (once 금지: 다른 메시지가 먼저 올 수 있음)
    window.addEventListener('message', onMessage);
    // ready에는 담긴 정보가 없고 부모 주소를 아직 모르므로 '*' (보안 정책 6장: 받는 쪽은 init에서 검사)
    window.parent.postMessage({ type: 'ragdesk:ready' }, '*');
    return () => window.removeEventListener('message', onMessage);
  }, [connect]);

  useEffect(() => {
    if (session.status === 'ready') formRef.current?.focus();
  }, [session.status]);

  useEffect(() => {
    if (window.parent === window) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !event.isComposing) requestClose(); // 한글 조합 중 Esc는 조합 취소
    };
    const onMessage = (event: MessageEvent) => {
      if (event.source === window.parent && event.data?.type === 'ragdesk:open') formRef.current?.focus();
    };
    window.addEventListener('keydown', onKeyDown);
    window.addEventListener('message', onMessage);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('message', onMessage);
    };
  }, []);

  if (window.parent === window) {
    return <p className="rw-notice">이 화면은 사이트에 설치된 챗봇 버튼으로만 열 수 있습니다.</p>;
  }
  if (session.status === 'connecting') {
    return (
      <p className="rw-notice" role="status">
        챗봇에 연결하는 중입니다…
      </p>
    );
  }
  if (session.status === 'failed') {
    return (
      <p className="rw-notice" role="alert">
        {session.message}
      </p>
    );
  }

  const { settings } = session;
  const accent = settings.color && HEX_COLOR.test(settings.color) ? settings.color : undefined;
  const title = settings.botName || settings.siteName || '챗봇';

  const startNew = () => {
    reset();
    formRef.current?.focus();
  };

  return (
    <div className="rw-frame" style={accent ? ({ '--rw-accent': accent } as CSSProperties) : undefined}>
      <header className="rw-header">
        <span className="rw-avatar" aria-hidden="true">
          🤖
        </span>
        <h1 className="rw-title">{title}</h1>
        <button type="button" className="rw-new" onClick={startNew} disabled={sending || messages.length === 0}>
          새 대화
        </button>
        <button type="button" className="rw-close" onClick={requestClose} aria-label="챗봇 닫기">
          <span aria-hidden="true">✕</span>
        </button>
      </header>
      <MessageList
        welcome={settings.welcome || `안녕하세요. ${title}입니다. 궁금한 점을 물어보세요.`}
        messages={messages}
        sending={sending}
        onRetry={retry}
      />
      <QuestionForm ref={formRef} sending={sending} onSend={send} />
    </div>
  );
}
