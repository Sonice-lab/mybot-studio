import { type FormEvent, type KeyboardEvent, type Ref, useImperativeHandle, useRef, useState } from 'react';
import { QUESTION_MAX_LENGTH } from '../hooks/useWidgetChat';

export interface QuestionFormHandle {
  focus: () => void;
}

interface Props {
  ref: Ref<QuestionFormHandle>;
  sending: boolean;
  onSend: (question: string) => boolean;
}

// Enter 전송, Shift+Enter 줄바꿈. 전송 중에는 입력은 되고 전송만 막음 (포커스 유지)
export function QuestionForm({ ref, sending, onSend }: Props) {
  const [value, setValue] = useState('');
  const inputRef = useRef<HTMLTextAreaElement>(null);
  useImperativeHandle(ref, () => ({ focus: () => inputRef.current?.focus() }), []);

  const length = value.trim().length;
  const tooLong = length > QUESTION_MAX_LENGTH;
  const canSend = !sending && length > 0 && !tooLong;

  const submit = () => {
    if (canSend && onSend(value)) setValue('');
  };

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    submit();
  };

  const onKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault(); // 한글 조합 중 Enter는 글자 확정이라 전송하지 않음
      submit();
    }
  };

  return (
    <form className="rw-form" onSubmit={onSubmit}>
      <label htmlFor="rw-question" className="rw-sr-only">
        질문 입력
      </label>
      <textarea
        id="rw-question"
        ref={inputRef}
        className="rw-input"
        rows={2}
        value={value}
        onChange={(e) => setValue(e.target.value)}
        onKeyDown={onKeyDown}
        placeholder="궁금한 점을 물어보세요"
        aria-invalid={tooLong}
        aria-describedby="rw-question-help"
      />
      <div className="rw-form-row">
        <span id="rw-question-help" className={tooLong ? 'rw-help rw-help-error' : 'rw-help'} aria-live="polite">
          {tooLong ? `${QUESTION_MAX_LENGTH} 자 이하로 줄여 주세요. ` : ''}
          {length}/{QUESTION_MAX_LENGTH} 자
        </span>
        <button type="submit" className="rw-send" disabled={!canSend}>
          {sending ? '보내는 중' : '보내기'}
        </button>
      </div>
    </form>
  );
}
