import { type ReactNode, useEffect, useRef } from 'react';
import type { ChatMessage } from '../hooks/useWidgetChat';

interface Props {
  welcome: string;
  messages: ChatMessage[];
  sending: boolean;
  onRetry: (messageId: string, requestKey: string, question: string) => void;
}

// 모든 문구는 텍스트로만 렌더링 (dangerouslySetInnerHTML 금지 → 답변 속 <script>도 글자로 보임)
// role="log": 새 말풍선을 화면 낭독기가 읽어 줌
export function MessageList({ welcome, messages, sending, onRetry }: Props) {
  const endRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    endRef.current?.scrollIntoView({ block: 'end' });
  }, [messages.length, sending]);

  return (
    <div className="rw-messages" role="log" aria-label="대화 내용" aria-busy={sending}>
      <Row role="bot">
        <p className="rw-bubble rw-bot">{welcome}</p>
      </Row>
      {messages.map((m) => (
        <Row key={m.id} role={m.role}>
          <div className={`rw-bubble rw-${m.role}${m.kind && m.kind !== 'answer' ? ' rw-notice-bubble' : ''}`}>
            <span className="rw-sr-only">{m.role === 'user' ? '내 질문: ' : '챗봇: '}</span>
            <p className="rw-text">{m.text}</p>
            {/* 출처(예: "참고: ○○ PDF 2페이지")는 표시하지 않음 — 운영자 검수 전용 (이슈 #50 규칙 3) */}
            <Contact text={m.contactText} url={m.contactUrl} />
            {m.retry && (
              <button
                type="button"
                className="rw-retry"
                disabled={sending}
                onClick={() => onRetry(m.id, m.retry!.requestKey, m.retry!.question)}
              >
                다시 보내기
              </button>
            )}
          </div>
        </Row>
      ))}
      {sending && (
        <Row role="bot">
          <p className="rw-bubble rw-bot rw-pending" role="status">
            답변을 준비하고 있습니다…
          </p>
        </Row>
      )}
      <div ref={endRef} />
    </div>
  );
}

// 챗봇 말풍선 앞에 로봇 아바타 (일러스트가 생기기 전까지 이모지 자리 표시)
function Row({ role, children }: { role: 'user' | 'bot'; children: ReactNode }) {
  return (
    <div className={`rw-row rw-row-${role}`}>
      {role === 'bot' && (
        <span className="rw-avatar" aria-hidden="true">
          🤖
        </span>
      )}
      {children}
    </div>
  );
}

// 문의처: 설정값이 http(s) 주소일 때만 링크 (javascript: 등 차단)
function Contact({ text, url }: { text?: string | null; url?: string | null }) {
  if (!text && !url) return null;
  const safeUrl = url && /^https?:\/\//i.test(url) ? url : null;
  return (
    <p className="rw-contact">
      문의처: {text}
      {text && safeUrl && ' '}
      {safeUrl && (
        <a href={safeUrl} target="_blank" rel="noopener noreferrer">
          {text ? '바로가기' : safeUrl}
          <span className="rw-sr-only"> (새 창)</span>
        </a>
      )}
    </p>
  );
}
