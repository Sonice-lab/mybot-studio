import { Client, ReconnectionTimeMode } from '@stomp/stompjs';
import type { StompSubscription } from '@stomp/stompjs';
import { useEffect, useRef, useState } from 'react';
import { getAccessToken } from '../../shared/api/tokenStore';
import { chatError, getMessages, getRoom, roomError } from './supportApi';
import type { ChatMessage, SupportRoom } from './supportApi';

type Connection =
  'connecting' | 'recovering' | 'connected' | 'reconnecting' | 'offline';
type Delivery = {
  id: string;
  text: string;
  state: 'pending' | 'sent' | 'failed';
  error?: string;
};
type RoomEvent =
  | { type: 'MESSAGE_CREATED'; roomId: string; payload: ChatMessage }
  | { type: 'ASSIGNMENT_CHANGED' | 'ROOM_CLOSED'; roomId: string };

function mergeMessages(messages: ChatMessage[]) {
  const bySeq = new Map(
    messages.map((message) => [BigInt(message.seq), message]),
  );
  return [...bySeq.keys()]
    .sort((a, b) => (a < b ? -1 : a > b ? 1 : 0))
    .map((seq) => bySeq.get(seq)!);
}

function tokenHasExpired(token: string) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const { exp } = JSON.parse(atob(payload)) as { exp?: number };
    return exp !== undefined && exp * 1000 <= Date.now();
  } catch {
    return false;
  }
}

export function useChatRoom(roomId: string, memberId: string) {
  const [room, setRoom] = useState<SupportRoom>();
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [deliveries, setDeliveries] = useState<Delivery[]>([]);
  const [connection, setConnection] = useState<Connection>('connecting');
  const [error, setError] = useState<string>();
  const publish = useRef<(text: string, id?: string) => boolean>(() => false);
  const retry = useRef<() => void>(() => {});

  useEffect(() => {
    let disposed = false;
    let generation = 0;
    let roomRequest = 0;
    let currentRoom: SupportRoom | undefined;
    let ready = false;
    let needsAuthCheck = false;
    let connectingToken: string | null = null;
    let lastSeq = 0n;
    let history: ChatMessage[] = [];
    let buffer: ChatMessage[] | undefined;
    let subscriptions: StompSubscription[] = [];
    const pending = new Map<string, ReturnType<typeof setTimeout>>();

    function updateDelivery(
      id: string,
      state: Delivery['state'],
      message?: string,
    ) {
      const timer = pending.get(id);
      if (timer !== undefined) clearTimeout(timer);
      pending.delete(id);
      setDeliveries((items) => {
        if (!items.some((item) => item.id === id && item.state !== 'sent'))
          return items;
        return items
          .filter((item) => state !== 'sent' || item.state !== 'sent')
          .map((item) =>
            item.id === id ? { ...item, state, error: message } : item,
          );
      });
    }

    function apply(incoming: ChatMessage[]) {
      history = mergeMessages([...history, ...incoming]);
      // Recover from the last contiguous sequence even if broadcasts arrive out of order.
      for (const message of history) {
        const seq = BigInt(message.seq);
        if (seq === lastSeq + 1n) lastSeq = seq;
      }
      setMessages(history);
      for (const message of incoming) {
        if (message.senderId === memberId && message.clientMessageId) {
          updateDelivery(message.clientMessageId, 'sent');
        }
      }
    }

    async function refreshRoom() {
      const request = ++roomRequest;
      try {
        const detail = await getRoom(roomId);
        if (!disposed && request === roomRequest) {
          currentRoom = detail;
          setRoom(detail);
        }
      } catch (cause) {
        if (!disposed && request === roomRequest) {
          setError(roomError(cause));
          throw cause;
        }
      }
    }

    function refreshPermissions() {
      if (currentRoom) {
        currentRoom = { ...currentRoom, canSend: false };
        setRoom(currentRoom);
      }
      void refreshRoom().catch(() => {});
    }

    async function recover(run: number) {
      const recovered: ChatMessage[] = [];
      let afterSeq = lastSeq;
      for (;;) {
        const page = await getMessages(roomId, afterSeq);
        if (disposed || run !== generation) return;
        let nextSeq = afterSeq;
        for (const message of page.messages) {
          const seq = BigInt(message.seq);
          if (seq > nextSeq) nextSeq = seq;
          recovered.push(message);
        }
        if (!page.hasMore) break;
        if (nextSeq === afterSeq)
          throw new Error('Message cursor did not advance');
        afterSeq = nextSeq;
      }
      apply([...recovered, ...(buffer ?? [])]);
      buffer = undefined;
    }

    const endpoint = new URL('/ws', window.location.href);
    endpoint.protocol = endpoint.protocol === 'https:' ? 'wss:' : 'ws:';
    const client = new Client({
      brokerURL: endpoint.href,
      heartbeatIncoming: 10_000,
      heartbeatOutgoing: 10_000,
      connectionTimeout: 10_000,
      reconnectDelay: 1_000,
      maxReconnectDelay: 30_000,
      reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
      beforeConnect: async () => {
        const rejected = needsAuthCheck;
        const token = getAccessToken();
        needsAuthCheck = false;
        try {
          // An authenticated GET uses the app's shared 401 refresh and retry flow.
          if (rejected || !token || tokenHasExpired(token)) await refreshRoom();
          if (disposed) return;
          const freshToken = getAccessToken();
          if (!freshToken || (rejected && freshToken === connectingToken)) {
            setError('실시간 연결에 필요한 인증을 확인해 주세요.');
            setConnection('offline');
            void client.deactivate({ force: true });
            return;
          }
          connectingToken = freshToken;
          client.connectHeaders = { Authorization: `Bearer ${freshToken}` };
        } catch {
          if (!disposed) {
            setConnection('offline');
            void client.deactivate({ force: true });
          }
        }
      },
      onConnect: () => {
        if (disposed) return;
        const run = ++generation;
        ready = false;
        buffer = [];
        setError(undefined);
        setConnection('recovering');
        subscriptions = [
          client.subscribe(`/topic/rooms/${roomId}`, ({ body }) => {
            if (disposed || run !== generation) return;
            const event = JSON.parse(body) as RoomEvent;
            if (event.roomId !== roomId) return;
            if (event.type === 'MESSAGE_CREATED') {
              if (buffer) buffer.push(event.payload);
              else {
                apply([event.payload]);
                if (BigInt(event.payload.seq) > lastSeq)
                  client.forceDisconnect();
              }
            } else if (
              event.type === 'ASSIGNMENT_CHANGED' ||
              event.type === 'ROOM_CLOSED'
            ) {
              refreshPermissions();
            }
          }),
          client.subscribe('/user/queue/chat-acks', ({ body }) => {
            if (disposed || run !== generation) return;
            const { clientMessageId } = JSON.parse(body) as {
              clientMessageId: string;
            };
            updateDelivery(clientMessageId, 'sent');
          }),
          client.subscribe('/user/queue/chat-errors', ({ body }) => {
            if (disposed || run !== generation) return;
            const { clientMessageId, code, message } = JSON.parse(body) as {
              clientMessageId: string | null;
              code: string;
              message: string;
            };
            if (!clientMessageId) {
              setError(chatError(code, message));
              return;
            }
            if (!pending.has(clientMessageId)) return;
            updateDelivery(clientMessageId, 'failed', chatError(code, message));
            if (
              [
                'ROOM_ASSIGNED_TO_OTHER',
                'ROOM_CLOSED',
                'FORBIDDEN',
                'RESOURCE_NOT_FOUND',
              ].includes(code)
            ) {
              refreshPermissions();
            }
          }),
        ];
        void Promise.all([refreshRoom(), recover(run)])
          .then(() => {
            if (disposed || run !== generation) return;
            ready = true;
            setConnection('connected');
          })
          .catch((cause: unknown) => {
            if (disposed || run !== generation) return;
            setError(roomError(cause));
            setConnection('offline');
          });
      },
      onStompError: ({ headers, body }) => {
        if (disposed) return;
        needsAuthCheck =
          !client.connected ||
          Boolean(connectingToken && tokenHasExpired(connectingToken));
        const code = headers['code'] ?? '';
        setError(
          chatError(
            code,
            body || headers['message'] || '실시간 연결에 실패했습니다.',
          ),
        );
        client.forceDisconnect();
      },
      onWebSocketClose: () => {
        if (disposed) return;
        generation++;
        subscriptions = [];
        buffer = undefined;
        ready = false;
        setConnection(client.active ? 'reconnecting' : 'offline');
        for (const id of pending.keys()) {
          updateDelivery(
            id,
            'failed',
            '연결이 끊겨 전송 결과를 확인하지 못했습니다.',
          );
        }
      },
    });

    async function start() {
      setConnection('connecting');
      setError(undefined);
      try {
        await refreshRoom();
        if (disposed) return;
        // Keep the REST transcript available when a WebSocket cannot be established.
        await recover(generation);
        if (disposed) return;
        if (getAccessToken()) client.activate();
        else {
          setError('실시간 연결에는 Access Token이 필요합니다.');
          setConnection('offline');
        }
      } catch (cause) {
        if (disposed) return;
        setError(roomError(cause));
        setConnection('offline');
      }
    }

    retry.current = () => {
      if (client.connected) client.forceDisconnect();
      else if (!client.active) void start();
    };
    publish.current = (text, retryId) => {
      if (
        !ready ||
        !client.connected ||
        !currentRoom?.canSend ||
        !text.trim() ||
        text.length > 2000
      )
        return false;
      const id = retryId ?? crypto.randomUUID();
      if (pending.has(id)) return false;
      setDeliveries((items) => [
        ...items.filter((item) => item.id !== id),
        { id, text, state: 'pending' },
      ]);
      pending.set(
        id,
        setTimeout(() => {
          updateDelivery(id, 'failed', '전송 확인 응답을 받지 못했습니다.');
        }, 10_000),
      );
      try {
        client.publish({
          destination: `/app/rooms/${roomId}/messages`,
          body: JSON.stringify({ clientMessageId: id, text }),
        });
      } catch {
        updateDelivery(id, 'failed', '메시지를 전송하지 못했습니다.');
      }
      return true;
    };

    void start();
    return () => {
      disposed = true;
      publish.current = () => false;
      retry.current = () => {};
      for (const timer of pending.values()) clearTimeout(timer);
      if (client.connected) {
        for (const subscription of subscriptions) subscription.unsubscribe();
      }
      void client.deactivate();
    };
  }, [roomId, memberId]);

  return {
    room,
    messages,
    deliveries,
    connection,
    error,
    send: (text: string, id?: string) => publish.current(text, id),
    reconnect: () => retry.current(),
  };
}
