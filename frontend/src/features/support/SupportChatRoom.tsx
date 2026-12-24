import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import type { To } from 'react-router';
import { useAuth } from '../../app/providers/useAuth';
import { paths } from '../../app/router/paths';
import { ErrorView } from '../../shared/ui/ErrorView';
import { useLoad } from '../../shared/hooks/useLoad';
import type { LoadState } from '../../shared/hooks/useLoad';
import { formatActivity, getProductionCustomerName } from './supportApi';
import { useChatRoom } from './useChatRoom';
import { WorkCardPanel } from './WorkCardPanel';
import {
  CancelJobButton,
  ProductionGuide,
  WorkChatMessage,
} from './WorkChatPresentation';
import {
  getAllWorkEvents,
  getCurrentWorkCard,
  getWorkMessageDetails,
} from './workCardApi';
import type { WorkCardJob, WorkEvent, WorkMessageDetails } from './workCardApi';
import { mergeChatTimeline } from './workCardFormat';
import './support.css';

const connectionLabels = {
  connecting: '연결 중',
  recovering: '메시지 동기화 중',
  connected: '실시간 연결됨',
  reconnecting: '재연결 중',
  offline: '연결 끊김',
};
const emptyWorkEvents: WorkEvent[] = [];
const emptyWorkDetails: WorkMessageDetails = {
  quotes: {},
  payments: {},
  submissions: {},
  failed: false,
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
            <h1>제작 문의 채팅방</h1>
            <Link className="button support-back" to={listLink}>
              목록으로
            </Link>
          </div>
          <ErrorView message="문의 채팅방을 찾을 수 없습니다." />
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
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);
  const [text, setText] = useState('');
  const [customerName, setCustomerName] = useState<string | null>(null);
  const transcript = useRef<HTMLDivElement>(null);
  const followLatest = useRef(true);
  const hasRoom = Boolean(chat.room);
  const activeJobId =
    chat.room?.currentCard?.jobId ?? chat.room?.activeJobId ?? undefined;
  const workRevision = chat.workRevision;
  const loadWorkEvents = useCallback(async () => {
    const items = hasRoom ? await getAllWorkEvents(roomId) : emptyWorkEvents;
    return {
      revision: workRevision,
      items,
      details: await getWorkMessageDetails(items),
    };
  }, [hasRoom, roomId, workRevision]);
  const loadJob = useCallback(
    async () => ({
      revision: workRevision,
      activeJobId,
      job: hasRoom ? await getCurrentWorkCard(roomId, activeJobId) : null,
    }),
    [hasRoom, roomId, activeJobId, workRevision],
  );
  const work = useLoad(loadWorkEvents, '업무 메시지를 불러오지 못했습니다.');
  const job = useLoad(loadJob, '현재 업무를 불러오지 못했습니다.');
  const events =
    work.state.status === 'ready' ? work.state.data.items : emptyWorkEvents;
  const workDetails =
    work.state.status === 'ready' ? work.state.data.details : emptyWorkDetails;
  const jobState: LoadState<WorkCardJob | null> =
    job.state.status !== 'ready'
      ? job.state
      : job.state.data.revision === workRevision &&
          job.state.data.activeJobId === activeJobId
        ? { status: 'ready', data: job.state.data.job }
        : { status: 'loading' };
  const currentJob = jobState.status === 'ready' ? jobState.data : null;
  const timeline = useMemo(
    () => mergeChatTimeline(chat.messages, events),
    [chat.messages, events],
  );
  const messageCount = timeline.length + chat.deliveries.length;
  const assignedAdmin = chat.room?.assignedAdmin;
  const assignedToOther = Boolean(
    operator && assignedAdmin && assignedAdmin.id !== memberId,
  );
  const readOnly = Boolean(
    operator && chat.room && (assignedToOther || !chat.room.canSend),
  );
  const canSend =
    !readOnly && chat.connection === 'connected' && chat.room?.canSend === true;
  const customerId = operator
    ? chat.messages.find(
        (message) =>
          message.senderId !== memberId &&
          (message.senderRole === 'CLIENT' ||
            (!message.senderRole && message.senderId !== assignedAdmin?.id)),
      )?.senderId
    : undefined;
  const participantName = operator ? customerName : null;
  const participantId = customerId;

  useEffect(() => {
    if (!operator || !hasRoom) return;
    let disposed = false;
    void getProductionCustomerName(roomId)
      .then((name) => {
        if (!disposed) setCustomerName(name);
      })
      .catch(() => {
        /* The message ID remains available if name lookup fails. */
      });
    return () => {
      disposed = true;
    };
  }, [operator, hasRoom, roomId]);

  useEffect(() => {
    const view = transcript.current;
    if (view && followLatest.current) view.scrollTop = view.scrollHeight;
  }, [timeline, chat.deliveries]);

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
        {(chat.error || participantName || participantId) && (
          <div className="support-chat-context">
            {chat.error && (
              <p role="alert" className="support-error">
                {chat.error}
              </p>
            )}
            {(participantName || participantId) && (
              <span className="support-chat-participant">
                <strong>{participantName ?? '회원'}</strong>
                {participantId && ` #${participantId}`}
              </span>
            )}
          </div>
        )}
        <div className="support-chat-top-actions">
          {!operator && chat.room && (
            <CancelJobButton job={currentJob} onChanged={chat.refreshWork} />
          )}
          <Link className="button support-back" to={listLink}>
            목록으로
          </Link>
        </div>
      </div>
      <div className="support-chat-heading">
        <div className="support-chat-header">
          <h1>제작 문의 채팅방 #{roomId}</h1>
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
              담당자{' '}
              {chat.room.assignedAdmin ? (
                <strong>{chat.room.assignedAdmin.name}</strong>
              ) : (
                '미배정'
              )}{' '}
              · {readOnly ? '전송 권한 없음' : '전송 가능'}
            </p>
          )}
        </div>
        {readOnly && (
          <div className="support-read-only-notice" role="status">
            <p>
              <strong>읽기 전용</strong>
              {' · '}
              {assignedToOther
                ? '다른 운영자가 담당 중인 문의입니다. 메시지 조회만 가능합니다.'
                : '현재 메시지 전송 권한을 확인하는 중입니다.'}
            </p>
          </div>
        )}
      </div>
      {chat.room && (
        <>
          {!operator && !chat.room.canSend && (
            <p>현재 이 문의 채팅방에서 메시지를 전송할 수 없습니다.</p>
          )}
          <div
            className={
              readOnly ? 'support-chat support-chat--read-only' : 'support-chat'
            }
          >
            {messageCount === 0 && work.state.status === 'ready' && (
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
                aria-label="문의 메시지"
                aria-describedby={
                  messageCount === 0 && work.state.status === 'ready'
                    ? 'support-empty-message'
                    : undefined
                }
                onKeyDown={(event) => {
                  if (
                    event.altKey ||
                    event.ctrlKey ||
                    event.metaKey ||
                    event.shiftKey ||
                    (event.key !== 'ArrowUp' && event.key !== 'ArrowDown')
                  ) return;
                  const target = event.target;
                  if (target instanceof HTMLElement &&
                      target.closest('input, textarea, select, [contenteditable="true"]')) return;
                  event.preventDefault();
                  event.currentTarget.scrollBy({
                    top: event.key === 'ArrowUp' ? -40 : 40,
                    behavior: 'instant',
                  });
                }}
                onScroll={(event) => {
                  const view = event.currentTarget;
                  followLatest.current =
                    view.scrollHeight - view.scrollTop - view.clientHeight < 48;
                }}
              >
                {(work.state.status === 'error' || jobState.status === 'error') && (
                  <ErrorView
                    message={work.state.status === 'error' ? work.state.message : jobState.status === 'error' ? jobState.message : undefined}
                    onRetry={() => {
                      if (work.state.status === 'error') work.reload();
                      if (jobState.status === 'error') job.reload();
                    }}
                  />
                )}
                {workDetails.failed && (
                  <ErrorView
                    message="일부 업무 메시지 상세 정보를 불러오지 못했습니다."
                    onRetry={work.reload}
                  />
                )}
                {work.state.status === 'loading' && (
                  <p role="status" className="support-work-loading">
                    업무 메시지를 불러오는 중입니다.
                  </p>
                )}
                <ol className="support-messages">
                  {timeline.map((item, index) => {
                    if (item.kind === 'work')
                      return (
                        <WorkChatMessage
                          key={`work:${item.data.id}`}
                          event={item.data}
                          events={events}
                          job={currentJob}
                          details={workDetails}
                          operator={operator}
                          now={now}
                          onChanged={chat.refreshWork}
                        />
                      );
                    const message = item.data;
                    const own = message.senderId === memberId;
                    // REST history has only senderId. In a P0 production room,
                    // messages from the assigned admin are the operator side.
                    const fromOperator = message.senderRole
                      ? message.senderRole === 'ADMIN'
                      : own || message.senderId === assignedAdmin?.id;
                    const rightAligned = operator ? fromOperator : own;
                    const next = timeline[index + 1];
                    const showTime =
                      !next ||
                      next.kind === 'work' ||
                      Math.floor(Date.parse(message.createdAt) / 60_000) !==
                        Math.floor(Date.parse(next.data.createdAt) / 60_000);

                    return (
                      <li
                        key={`message:${message.seq}`}
                        className={
                          rightAligned ? 'support-right-message' : undefined
                        }
                      >
                        <div className="support-message-line">
                          {own && (
                            <small className="support-message-status">
                              전송 완료
                            </small>
                          )}
                          <div className="support-message">
                            <p>{message.text}</p>
                          </div>
                        </div>
                        {showTime && (
                          <time
                            className="support-message-time"
                            dateTime={message.createdAt}
                          >
                            {formatActivity(message.createdAt)}
                          </time>
                        )}
                      </li>
                    );
                  })}
                  {chat.deliveries.map((item) => (
                    <li key={item.id} className="support-right-message">
                      <div className="support-message-line">
                        <div className="support-message-status" role="status">
                          <small>
                            {item.state === 'pending'
                              ? '전송 확인 중'
                              : item.state === 'sent'
                                ? '전송 완료'
                                : item.error}
                          </small>
                          {item.state === 'failed' && !readOnly && (
                            <button
                              type="button"
                              className="button"
                              disabled={!canSend}
                              onClick={() => chat.send(item.text, item.id)}
                            >
                              재전송
                            </button>
                          )}
                        </div>
                        <div className="support-message">
                          <p>{item.text}</p>
                        </div>
                      </div>
                    </li>
                  ))}
                </ol>
              </div>
            </div>
            {operator ? (
              <WorkCardPanel
                room={chat.room}
                workRevision={chat.workRevision}
                jobState={jobState}
                onChanged={chat.refreshWork}
                canOperate={!assignedToOther}
                customer={
                  participantId || participantName
                    ? { id: participantId, name: participantName ?? '고객' }
                    : undefined
                }
                details={workDetails}
              />
            ) : (
              <ProductionGuide state={jobState} />
            )}
            {!readOnly && (
              <form
                className="support-compose"
                onSubmit={(event) => {
                  event.preventDefault();
                  if (canSend && chat.send(text)) {
                    followLatest.current = true;
                    setText('');
                  }
                }}
              >
                <span className="support-character-count">
                  {text.length} / 2,000 자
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
                    onKeyDown={(event) => {
                      if (
                        event.key !== 'Enter' ||
                        event.shiftKey ||
                        event.nativeEvent.isComposing ||
                        event.nativeEvent.keyCode === 229
                      )
                        return;

                      event.preventDefault();
                      if (!event.repeat && canSend && text.trim()) {
                        event.currentTarget.form?.requestSubmit();
                      }
                    }}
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
            )}
          </div>
        </>
      )}
    </>
  );
}
