// C05 고객용 테스트 질문 입력 목록 (질문 문자열 목록, 최소 5개, 행 추가·삭제)
import { useEffect, useRef } from 'react';

export interface QuestionRow {
  key: number;
  text: string;
}

export const MIN_QUESTIONS = 5;
export const MAX_QUESTION_LENGTH = 500;

interface Props {
  rows: QuestionRow[];
  disabled: boolean;
  listError?: string;
  rowErrors: Record<number, string>;
  onChange: (text: string, key: number) => void;
  onAdd: () => void;
  onRemove: (key: number) => void;
}

export function SubmissionQuestionList({
  rows,
  disabled,
  listError,
  rowErrors,
  onChange,
  onAdd,
  onRemove,
}: Props) {
  // 삭제 뒤 포커스를 옮길 질문 칸의 key
  const focusKey = useRef<number | null>(null);

  useEffect(() => {
    if (focusKey.current === null) return;
    document.getElementById(`c05-question-${focusKey.current}`)?.focus();
    focusKey.current = null;
  }, [rows]);

  const remove = (index: number) => {
    const neighbor = rows[index + 1] ?? rows[index - 1];
    focusKey.current = neighbor ? neighbor.key : null;
    onRemove(rows[index].key);
  };

  return (
    <fieldset
      className="c05-fieldset"
      aria-describedby={
        listError ? 'c05-questions-help c05-questions-error' : 'c05-questions-help'
      }
    >
      <legend>테스트 질문</legend>
      <p id="c05-questions-help" className="c05-help">
        제출한 자료로 챗봇이 답할 수 있는지 확인할 질문을 {MIN_QUESTIONS}개
        이상 입력해 주세요. 질문당 최대 {MAX_QUESTION_LENGTH}자.
      </p>
      <ol className="c05-questions">
        {rows.map((row, index) => {
          const error = rowErrors[row.key];
          const inputId = `c05-question-${row.key}`;
          return (
            <li key={row.key} className="c05-question">
              <label className="c05-label" htmlFor={inputId}>
                질문 {index + 1}
              </label>
              <div className="c05-question-row">
                <input
                  id={inputId}
                  className="c05-input"
                  type="text"
                  value={row.text}
                  maxLength={MAX_QUESTION_LENGTH}
                  disabled={disabled}
                  aria-invalid={error ? true : undefined}
                  aria-describedby={error ? `${inputId}-error` : undefined}
                  onChange={(event) => onChange(event.target.value, row.key)}
                />
                <button
                  type="button"
                  className="button"
                  aria-label={`질문 ${index + 1} 삭제`}
                  disabled={disabled || rows.length <= MIN_QUESTIONS}
                  onClick={() => remove(index)}
                >
                  삭제
                </button>
              </div>
              <div className="c05-field-feedback">
                {error && (
                  <p id={`${inputId}-error`} className="c05-error">{error}</p>
                )}
                <span className="c05-help c05-count">({row.text.length}/{MAX_QUESTION_LENGTH}자)</span>
              </div>
            </li>
          );
        })}
      </ol>
      {listError && (
        <p id="c05-questions-error" className="c05-error">
          {listError}
        </p>
      )}
      <button
        type="button"
        className="button c05-add"
        disabled={disabled}
        onClick={onAdd}
      >
        질문 추가
      </button>
    </fieldset>
  );
}
