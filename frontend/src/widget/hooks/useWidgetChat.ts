import { type Dispatch, type SetStateAction, useCallback, useRef, useState } from 'react';
import { type PublicSettings, type QuestionResponse, WidgetApiError, type WidgetSession, widgetApi } from '../api/widgetApi';
import { useConversation } from './useConversation';

export const QUESTION_MAX_LENGTH = 500;

// 화면에 보이는 상태별 말풍선 종류
export type BotMessageKind =
  | 'answer'
  | 'fallback' // 근거 부족 → 문의처
  | 'insufficient' // 토큰 부족 → 문의처
  | 'error' // 답변 생성 오류 → 문의처·다시 질문
  | 'rateLimited' // 요청 제한 → 잠시 후 직접 다시
  | 'unavailable' // 챗봇 사용 불가
  | 'network'; // 응답을 못 받음 → 같은 requestKey로 다시 보내기

export interface ChatMessage {
  id: string;
  role: 'user' | 'bot';
  kind?: BotMessageKind;
  text: string;
  contactText?: string | null;
  contactUrl?: string | null;
  retry?: { requestKey: string; question: string }; // network일 때만
}

export type SessionState =
  | { status: 'connecting' }
  | { status: 'ready'; settings: PublicSettings }
  | { status: 'failed'; message: string };

// 토큰 만료 30초 전부터는 미리 재발급
const REFRESH_MARGIN_MS = 30_000;

// 대화는 React 메모리에만 (접기·열기 유지, 새로고침·새 대화 초기화). 질문할 때 최근 5쌍을 같이 보냄 (#81)
export function useWidgetChat(publicId: string) {
  const [session, setSession] = useState<SessionState>({ status: 'connecting' });
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [sending, setSending] = useState(false);
  const tokenRef = useRef<WidgetSession | null>(null);
  const parentOriginRef = useRef<string | null>(null);
  const { contextFor, remember, clear } = useConversation();

  const issueToken = useCallback(async () => {
    const issued = await widgetApi.createSession(publicId, parentOriginRef.current!);
    tokenRef.current = issued;
    return issued;
  }, [publicId]);

  // 부모 페이지 주소를 받은 뒤 한 번 호출
  const connect = useCallback(
    async (parentOrigin: string) => {
      parentOriginRef.current = parentOrigin;
      try {
        const issued = await issueToken();
        setSession({ status: 'ready', settings: issued.publicSettings });
      } catch (e) {
        setSession({ status: 'failed', message: sessionErrorMessage(e) });
      }
    },
    [issueToken],
  );

  const validToken = useCallback(async () => {
    const current = tokenRef.current;
    if (current && new Date(current.expiresAt).getTime() - Date.now() > REFRESH_MARGIN_MS) {
      return current.token;
    }
    return (await issueToken()).token;
  }, [issueToken]);

  const ask = useCallback(
    async (requestKey: string, question: string) => {
      setSending(true);
      const context = contextFor(requestKey);
      try {
        let res: QuestionResponse;
        try {
          res = await widgetApi.ask(publicId, await validToken(), requestKey, question, context);
        } catch (e) {
          // 토큰 만료·무효(401)면 재발급 후 같은 requestKey로 한 번만 다시
          if (!(e instanceof WidgetApiError && e.status === 401)) throw e;
          res = await widgetApi.ask(publicId, (await issueToken()).token, requestKey, question, context);
        }
        const reply = toBotMessage(res);
        remember(res.outcome, question, reply.text);
        addMessage(setMessages, reply);
      } catch (e) {
        addMessage(setMessages, errorToBotMessage(e, requestKey, question));
      } finally {
        setSending(false);
      }
    },
    [publicId, validToken, issueToken, contextFor, remember],
  );

  // 화면 검증과 서버 검증 동일: 앞뒤 공백 제거 후 1~500자, 잘라내지 않음
  const send = useCallback(
    (raw: string) => {
      const question = raw.trim();
      if (sending || question.length === 0 || question.length > QUESTION_MAX_LENGTH) return false;
      addMessage(setMessages, { role: 'user', text: question });
      void ask(crypto.randomUUID(), question);
      return true;
    },
    [sending, ask],
  );

  // 네트워크 실패 말풍선의 "다시 보내기" — 같은 requestKey라 서버가 중복 차감하지 않음
  const retry = useCallback(
    (messageId: string, requestKey: string, question: string) => {
      if (sending) return;
      setMessages((prev) => prev.filter((m) => m.id !== messageId));
      void ask(requestKey, question);
    },
    [sending, ask],
  );

  const reset = useCallback(() => {
    clear();
    setMessages([]);
  }, [clear]);

  return { session, messages, sending, connect, send, retry, reset };
}

function addMessage(set: Dispatch<SetStateAction<ChatMessage[]>>, message: Omit<ChatMessage, 'id'>) {
  set((prev) => [...prev, { ...message, id: crypto.randomUUID() }]);
}

function toBotMessage(res: QuestionResponse): Omit<ChatMessage, 'id'> {
  const contact = { contactText: res.contactText, contactUrl: res.contactUrl };
  switch (res.outcome) {
    case 'ANSWERED':
      return { role: 'bot', kind: 'answer', text: res.answer ?? '' };
    case 'FALLBACK':
      return { role: 'bot', kind: 'fallback', text: '등록된 자료에서 답을 찾지 못했습니다. 아래 문의처로 문의해 주세요.', ...contact };
    case 'INSUFFICIENT_TOKEN':
      return { role: 'bot', kind: 'insufficient', text: '지금은 챗봇 답변을 이용할 수 없습니다. 아래 문의처로 문의해 주세요.', ...contact };
    case 'ERROR':
      return {
        role: 'bot',
        kind: 'error',
        text: '답변을 만드는 중 문제가 생겼습니다. 잠시 후 다시 질문하시거나 아래 문의처로 문의해 주세요.',
        ...contact,
      };
  }
}

function errorToBotMessage(e: unknown, requestKey: string, question: string): Omit<ChatMessage, 'id'> {
  const status = e instanceof WidgetApiError ? e.status : 0;
  const code = e instanceof WidgetApiError ? e.code : null;
  if (status === 429) {
    return { role: 'bot', kind: 'rateLimited', text: '질문이 많아 잠시 쉬어 갑니다. 잠시 후 다시 보내 주세요.' };
  }
  if (code === 'BOT_UNAVAILABLE' || code === 'ORIGIN_NOT_ALLOWED') {
    return { role: 'bot', kind: 'unavailable', text: (e as WidgetApiError).message };
  }
  if (code === 'QUESTION_IN_PROGRESS' || code === 'QUESTION_ALREADY_PROCESSED') {
    return { role: 'bot', kind: 'error', text: (e as WidgetApiError).message };
  }
  if (status === 0 || status >= 500) {
    // 서버가 처리했는지 모름 → 같은 requestKey로 다시 보내게 함
    return { role: 'bot', kind: 'network', text: '답변을 받지 못했습니다. 다시 보내 주세요.', retry: { requestKey, question } };
  }
  return { role: 'bot', kind: 'error', text: '질문을 보내지 못했습니다. 내용을 확인한 뒤 다시 질문해 주세요.' };
}

function sessionErrorMessage(e: unknown) {
  if (e instanceof WidgetApiError) {
    if (e.status === 429) return '접속이 많습니다. 잠시 후 다시 열어 주세요.';
    if (e.status === 404) return '챗봇을 찾을 수 없습니다.';
    if (e.status === 403 || e.status === 409) return e.message;
  }
  return '챗봇에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}
