// 목록에서 "화면에 실제로 보인" 미확인 알림만 확인 처리 (BR-NOT-01, AC-57a)
// - 목록 안에서 절반 이상 보인 항목만 확인 대상 (스크롤해야 보이는 항목은 보일 때까지 보내지 않음)
// - 받아 오기만 하고 보이지 않은 ID는 보내지 않음
// - 짧은 시간에 보인 항목을 모아 1번에 보냄 (최대 100개씩)
// - 목록이 닫힐 때 아직 안 보낸 "이미 보인" ID는 마저 보냄
// - IntersectionObserver가 없는 환경에서는 확인 처리하지 않음 (보였는지 알 수 없으므로)
import { useCallback, useEffect, useRef, type RefObject } from 'react';
import { ACKNOWLEDGE_MAX_IDS, notificationApi } from './notificationApi';

const FLUSH_DELAY_MS = 300;
const VISIBLE_RATIO = 0.5;

// 미확인 항목 요소에 붙이는 속성 (값 = 알림 ID 문자열)
export const UNREAD_ID_ATTRIBUTE = 'data-unread-id';

export function useAcknowledgeVisible(
  rootRef: RefObject<HTMLElement | null>,
  itemsKey: unknown, // 목록이 바뀌면(더 보기 등) 새 항목을 다시 관찰
  onAcknowledged: () => void,
): void {
  const pendingRef = useRef(new Set<string>()); // 보였지만 아직 안 보낸 ID
  const sentRef = useRef(new Set<string>()); // 보냈거나 보내는 중인 ID
  const timerRef = useRef<number | null>(null);
  const onAcknowledgedRef = useRef(onAcknowledged);

  useEffect(() => {
    onAcknowledgedRef.current = onAcknowledged;
  }, [onAcknowledged]);

  const flush = useCallback(() => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }
    const ids = [...pendingRef.current].filter(
      (id) => !sentRef.current.has(id),
    );
    pendingRef.current.clear();
    if (ids.length === 0) return;

    for (let i = 0; i < ids.length; i += ACKNOWLEDGE_MAX_IDS) {
      const chunk = ids.slice(i, i + ACKNOWLEDGE_MAX_IDS);
      chunk.forEach((id) => sentRef.current.add(id));
      notificationApi
        .acknowledge(chunk)
        .then(() => onAcknowledgedRef.current())
        .catch(() => {
          // 실패한 ID는 다음에 목록을 다시 열었을 때 재시도되도록 기록에서 뺌
          chunk.forEach((id) => sentRef.current.delete(id));
        });
    }
  }, []);

  useEffect(() => {
    const root = rootRef.current;
    if (!root || typeof IntersectionObserver === 'undefined') return;

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (
            !entry.isIntersecting ||
            entry.intersectionRatio < VISIBLE_RATIO
          ) {
            continue;
          }
          const id = entry.target.getAttribute(UNREAD_ID_ATTRIBUTE);
          observer.unobserve(entry.target);
          if (!id || sentRef.current.has(id)) continue;
          pendingRef.current.add(id);
        }
        if (pendingRef.current.size > 0 && timerRef.current === null) {
          timerRef.current = window.setTimeout(flush, FLUSH_DELAY_MS);
        }
      },
      { root, threshold: VISIBLE_RATIO },
    );

    root
      .querySelectorAll(`[${UNREAD_ID_ATTRIBUTE}]`)
      .forEach((element) => observer.observe(element));

    return () => observer.disconnect();
  }, [rootRef, itemsKey, flush]);

  // 목록이 닫힐 때(컴포넌트 제거) 이미 보인 ID는 마저 보냄
  useEffect(() => flush, [flush]);
}
