import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import type { To } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ErrorView } from '../../shared/ui/ErrorView';
import { formatActivity } from './supportApi';
import { useChatRoom } from './useChatRoom';
import './support.css';

const connectionLabels = {
  connecting: '연결 중',
  recovering: '메시지 동기화 중',
  connected: '실시간 연결됨',
  reconnecting: '재연결 중',
  offline: '연결 끊김',
};

export function SupportChatRoom({ operator = false }: { operator?: boolean }) {
  const { roomId } = useParams();
  const { me } = useAuth();
  const { state } = useLocation();
  const listPath = operator ? paths.O13 : paths.C03;
  const saved = state?.returnTo as
    { pathname?: string; search?: string } | undefined;
  const listLink =
    saved?.pathname === listPath
      ? { pathname: listPath, search: saved.search ?? '' }
      : listPath;

  return (
    <section className="support-page support-viewport support-chat-page">
      {roomId && /^[1-9]\d*$/.test(roomId) && me ? (
        <ChatContent
          key={JSON.stringify([roomId, me.id])}
          roomId={roomId}
          memberId={me.id}
          operator={operator}
          listLink={listLink}
        />
      ) : (
        <>
          <div className="support-chat-header">
            <h1>{operator ? '제작 문의 채팅방' : '제작 상담방'}</h1>
            <Link className="button support-back" to={listLink}>
              목록으로
            </Link>
          </div>
          <ErrorView message="상담방을 찾을 수 없습니다." />
        </>
      )}
    </section>
  );
}

function ChatContent({
  roomId,
  memberId,
  operator,
  listLink,
}: {
  roomId: string;
  memberId: string;
  operator: boolean;
  listLink: To;
}) {
  const chat = useChatRoom(roomId, memberId);
  const [text, setText] = useState('');
  const transcript = useRef<HTMLDivElement>(null);
  const followLatest = useRef(true);
  const canSend =
    chat.connection === 'connected' && chat.room?.canSend === true;
  const messageCount = chat.messages.length;
  const hasRoom = Boolean(chat.room);

  useEffect(() => {
    const view = transcript.current;
    if (view && followLatest.current) view.scrollTop = view.scrollHeight;
  }, [messageCount]);

  useEffect(() => {
    const view = transcript.current;
    if (!hasRoom || !view) return;
    const observer = new ResizeObserver(() => {
      if (followLatest.current) view.scrollTop = view.scrollHeight;
    });
    observer.observe(view);
    return () => observer.disconnect();
  }, [hasRoom]);

  return (
    <>
      <div className="support-chat-topbar">
        {chat.error && (
          <p role="alert" className="support-error">
            {chat.error}
          </p>
        )}
        <Link className="button support-back" to={listLink}>
          목록으로
        </Link>
      </div>
      <div className="support-chat-heading">
        <div className="support-chat-header">
          <h1>
            {operator ? '제작 문의 채팅방' : '제작 상담방'} #{roomId}
          </h1>
          <div className="support-connection">
            <span
              className={`support-connection-status support-connection-status--${chat.connection}`}
              role="status"
            >
              {connectionLabels[chat.connection]}
            </span>
            {chat.connection === 'offline' && (
              <button
                type="button"
                className="button support-reconnect"
                onClick={chat.reconnect}
              >
                재연결
              </button>
            )}
          </div>
          {operator && chat.room && (
            <p className="support-chat-assignee">
              담당자 {chat.room.assignedAdmin?.name ?? '미배정'} ·{' '}
              {chat.room.canSend ? '전송 가능' : '전송 권한 없음'}
            </p>
          )}
        </div>
      </div>
      {chat.room && (
        <>
          {!operator && !chat.room.canSend && (
            <p>현재 이 상담방에서 메시지를 전송할 수 없습니다.</p>
          )}
          <div className="support-chat">
            {messageCount === 0 && (
              <p
                id="support-empty-message"
                className="support-transcript-empty"
              >
                표시할 메시지가 없습니다.
              </p>
            )}
            <div className="support-conversation">
              <div
                ref={transcript}
                className="support-transcript"
                tabIndex={0}
                role="log"
                aria-label="상담 메시지"
                aria-describedby={
                  messageCount === 0 ? 'support-empty-message' : undefined
                }
                onScroll={(event) => {
                  const view = event.currentTarget;
                  followLatest.current =
                    view.scrollHeight - view.scrollTop - view.clientHeight < 48;
                }}
              >
                <ol className="support-messages">
                  {chat.messages.map((message) => (
                    <li
                      key={message.seq}
                      className={
                        message.senderId === memberId
                          ? 'support-own-message'
                          : undefined
                      }
                    >
                      <div className="support-message">
                        <span>
                          {message.senderId === memberId
                            ? '나'
                            : `회원 #${message.senderId}`}
                        </span>
                        <time dateTime={message.createdAt}>
                          {formatActivity(message.createdAt)}
                        </time>
                        <p>{message.text}</p>
                      </div>
                    </li>
                  ))}
                </ol>
              </div>
              <ul
                className="support-deliveries"
                aria-label="전송 결과"
                aria-live="polite"
              >
                {chat.deliveries.map((item) => (
                  <li key={item.id}>
                    <span>{item.text}</span>
                    <small>
                      {item.state === 'pending'
                        ? '전송 확인 중'
                        : item.state === 'sent'
                          ? '전송 완료'
                          : item.error}
                    </small>
                    {item.state === 'failed' && (
                      <button
                        type="button"
                        className="button"
                        disabled={!canSend}
                        onClick={() => chat.send(item.text, item.id)}
                      >
                        재전송
                      </button>
                    )}
                  </li>
                ))}
              </ul>
            </div>
            <aside className="support-work-card">
              <h2>업무 카드</h2>
              <div className="support-work-card-grid">
                <p>표시할 업무 카드가 없습니다.</p>
              </div>
            </aside>
            <form
              className="support-compose"
              onSubmit={(event) => {
                event.preventDefault();
                if (chat.send(text)) {
                  followLatest.current = true;
                  setText('');
                }
              }}
            >
              <span className="support-character-count">
                {text.length} / 2,000자
              </span>
              <div className="support-compose-input">
                <textarea
                  id="support-message-input"
                  aria-label="메시지"
                  placeholder="메시지를 입력해 주세요"
                  rows={1}
                  maxLength={2000}
                  value={text}
                  disabled={!chat.room.canSend}
                  onChange={(event) => setText(event.target.value)}
                />
                <button
                  type="submit"
                  className="button button--primary"
                  disabled={!canSend || !text.trim()}
                >
                  전송
                </button>
              </div>
            </form>
          </div>
        </>
      )}
    </>
  );
}
