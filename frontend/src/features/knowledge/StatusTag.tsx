import type { ReactNode } from 'react';

// 상태 표시. 색만으로 구분하지 않도록 점(●)과 글자를 같이 보여 줌 (스타일은 chatbot.css의 bot-badge)
export function StatusTag({
  tone,
  children,
}: {
  tone: 'on' | 'off' | 'warn';
  children: ReactNode;
}) {
  return (
    <span className={`bot-badge bot-badge--${tone}`}>
      <span aria-hidden="true">●</span> {children}
    </span>
  );
}
