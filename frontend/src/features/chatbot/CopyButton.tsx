// 글자를 클립보드에 복사. 복사에 실패하면(권한·http 주소 등) 직접 선택해 복사하라고 안내
import { useState } from 'react';

type CopyState = 'idle' | 'done' | 'failed';

export function CopyButton({
  text,
  label = '복사하기',
  className = 'button',
}: {
  text: string;
  label?: string;
  className?: string;
}) {
  const [state, setState] = useState<CopyState>('idle');

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      setState('done');
    } catch {
      setState('failed');
    }
  };

  return (
    <>
      <button type="button" className={className} onClick={() => void copy()}>
        {label}
      </button>
      {/* 화면 낭독기가 결과를 읽도록 항상 있는 영역 안에서 문구만 바꿈 */}
      <span className="bot-copy-result" role="status">
        {state === 'done' && '복사했습니다.'}
        {state === 'failed' &&
          '복사하지 못했습니다. 직접 선택해 복사해 주세요.'}
      </span>
    </>
  );
}
