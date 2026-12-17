import { useCallback, useRef } from 'react';
import type { QuestionOutcome, Turn } from '../api/widgetApi';

// 서버 검증과 같은 값 (QuestionFacade)
const MAX_TURNS = 5;
const ANSWER_MAX_LENGTH = 4000;

// 후속 질문용 최근 문답 (#81). 화면 말풍선과 별개로 React 메모리에만 둠
export function useConversation() {
  const turns = useRef<Turn[]>([]);
  // requestKey별로 처음 보낼 때의 맥락: "다시 보내기"도 같은 내용으로 나가게
  const sent = useRef(new Map<string, Turn[]>());

  const contextFor = useCallback((requestKey: string) => {
    let context = sent.current.get(requestKey);
    if (!context) {
      context = turns.current;
      sent.current.set(requestKey, context);
    }
    return context;
  }, []);

  // 정상 답변·근거 부족 안내만 맥락에 넣음. 토큰 부족·오류는 제외
  const remember = useCallback((outcome: QuestionOutcome, question: string, answer: string) => {
    if (outcome !== 'ANSWERED' && outcome !== 'FALLBACK') return;
    // 서버가 거절할 쌍을 넣으면 이후 질문이 전부 400이 됨
    if (!answer.trim() || answer.length > ANSWER_MAX_LENGTH) return;
    turns.current = [...turns.current, { question, answer }].slice(-MAX_TURNS);
  }, []);

  const clear = useCallback(() => {
    turns.current = [];
    sent.current.clear();
  }, []);

  return { contextFor, remember, clear };
}
