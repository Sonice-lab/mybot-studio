// O05 테스트 질문 영역 (#103, F-APP-004·F-GEN-006, API-03-08)
// 고객 질문(켜진 것 5개 이상, 각각 기대 페이지 1~쪽수 복수 가능) + 범위 밖 질문(켜진 것 정확히 2개, 기대 페이지 없음)
// 삭제는 없고 켜기/끄기만. 새 질문은 id 없이 보냄. 저장하면 질문 버전이 올라 이전 자동 테스트는 현재 기준이 아니게 됨
import { useId, useRef, useState, type ReactNode } from 'react';
import { generatePath, Link } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError, type FieldError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { JobDetailStatusBadge } from '../production/JobDetailStatusBadge';
import { knowledgeApi } from './knowledgeApi';
import {
  canEditQuestions,
  canRetest,
  CUSTOMER_QUESTIONS_MIN,
  OUTSIDE_QUESTIONS_EXACT,
  TEST_QUESTION_MAX,
} from './knowledgeFormat';
import type {
  JobDetail,
  TestQuestion,
  TestQuestionInput,
  TestQuestionKind,
} from './types';

interface Row {
  key: string;
  id: string | null; // 새로 추가한 질문은 null
  kind: TestQuestionKind;
  text: string;
  pages: string; // 입력 칸 그대로 ("4, 5")
  enabled: boolean;
}
function formatPageRanges(pages: number[]): string {
  const sorted = [...new Set(pages)].sort((a, b) => a - b);
  const ranges: string[] = [];
  for (let index = 0; index < sorted.length; index++) {
    const start = sorted[index];
    let end = start;
    while (sorted[index + 1] === end + 1) {
      end = sorted[++index];
    }
    ranges.push(start === end ? String(start) : `${start}~${end}`);
  }
  return ranges.join(', ');
}

function toRows(questions: TestQuestion[]): Row[] {
  return questions.map((q) => ({
    key: q.id,
    id: q.id,
    kind: q.kind,
    text: q.text,
    pages: formatPageRanges(q.expectedPages ?? []),
    enabled: q.enabled,
  }));
}

// "1~3, 5" → [1,2,3,5] (중복 제거·오름차순).
function parsePages(
  input: string,
  pageCount: number,
): { pages: number[]; error: string | null } {
  const tokens = input.replace(/\s*~\s*/g, '~').split(/[\s,]+/).filter(Boolean);
  if (tokens.length === 0) {
    return { pages: [], error: '기대 페이지를 1개 이상 입력해 주세요.' };
  }
  const pages: number[] = [];
  for (const token of tokens) {
    const match = /^(\d+)(?:~(\d+))?$/.exec(token);
    const start = Number(match?.[1]);
    const end = Number(match?.[2] ?? match?.[1]);
    if (!match || !Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start < 1 || end < start || end > pageCount) {
      return {
        pages: [],
        error: `기대 페이지는 1~${pageCount} 사이로 입력해 주세요. (예: 1~3, 5)`,
      };
    }
    for (let page = start; page <= end; page++) pages.push(page);
  }
  return { pages: [...new Set(pages)].sort((a, b) => a - b), error: null };
}

interface RowErrors {
  text: string | null;
  pages: string | null;
}

function rowErrors(row: Row, pageCount: number): RowErrors {
  const text =
    row.text.trim().length === 0
      ? '질문을 입력해 주세요.'
      : row.text.trim().length > TEST_QUESTION_MAX
        ? `질문은 ${TEST_QUESTION_MAX}자 이하로 입력해 주세요.`
        : null;
  // 범위 밖 질문은 기대 페이지가 없음. 꺼 둔 고객 질문은 비어 있어도 됨 (서버도 켜진 질문만 검사)
  const skipPages =
    row.kind === 'OUTSIDE' || (!row.enabled && row.pages.trim() === '');
  return {
    text,
    pages: skipPages ? null : parsePages(row.pages, pageCount).error,
  };
}

// 서버가 400에 담아 주는 칸별 오류: "questions[2].expectedPages" → 3번째 줄의 기대 페이지 칸
// 칸을 알 수 없으면 질문 칸에 붙임
function serverRowErrors(
  fieldErrors: FieldError[],
  rows: Row[],
): Record<string, RowErrors> {
  const result: Record<string, RowErrors> = {};
  for (const { field, message } of fieldErrors) {
    const match = /^questions\[(\d+)\](?:\.(\w+))?/.exec(field);
    const row = match ? rows[Number(match[1])] : undefined;
    if (!row) continue;
    const target = match?.[2] === 'expectedPages' ? 'pages' : 'text';
    const current = result[row.key] ?? { text: null, pages: null };
    current[target] ??= message;
    result[row.key] = current;
  }
  return result;
}

interface Props {
  job: JobDetail;
  onSaved: () => void; // 저장·실패(409) 뒤 최신 상태를 다시 불러옴
  readOnly?: boolean;
  header?: ReactNode;
}

export function TestQuestionEditor({ job, onSaved, readOnly = false, header }: Props) {
  const submission = job.latestSubmission;
  const initial = submission?.testQuestions ?? [];
  const [rows, setRows] = useState<Row[]>(() => toRows(initial));
  const [baseline, setBaseline] = useState(() =>
    JSON.stringify(toRows(initial)),
  );
  const [pending, setPending] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [serverErrors, setServerErrors] = useState<Record<string, RowErrors>>(
    {},
  );
  const [saved, setSaved] = useState(false);
  // 서버의 질문이 바뀌어 다시 내려오면(저장·재조회) 입력칸을 그 값으로 맞춤.
  // 컴포넌트를 key로 다시 만들면 "저장했습니다" 안내도 같이 사라져서, 렌더 중 상태 조정 방식을 씀
  // 수정 가능 여부가 바뀔 때(409 뒤 읽기 전용 전환 등)도 저장되지 않은 입력을 버리고 서버 값을 보여 줌
  const signature = JSON.stringify([initial, !readOnly && canEditQuestions(job)]);
  const [seenSignature, setSeenSignature] = useState(signature);
  if (seenSignature !== signature) {
    setSeenSignature(signature);
    setRows(toRows(initial));
    setBaseline(JSON.stringify(toRows(initial)));
    setServerErrors({});
  }
  const nextKey = useRef(1);
  const summaryId = useId();

  if (!submission) {
    return (
      <p className="bot-muted">제출된 자료가 없어 테스트 질문이 없습니다.</p>
    );
  }
  const { id: submissionId, pageCount } = submission;
  const editable = !readOnly && canEditQuestions(job);

  const customerOn = rows.filter(
    (r) => r.kind !== 'OUTSIDE' && r.enabled,
  ).length;
  const outsideOn = rows.filter(
    (r) => r.kind === 'OUTSIDE' && r.enabled,
  ).length;
  const customerMet = customerOn >= CUSTOMER_QUESTIONS_MIN;
  const outsideMet = outsideOn === OUTSIDE_QUESTIONS_EXACT;
  const countProblem = !customerMet
    ? `고객 질문은 최소 ${CUSTOMER_QUESTIONS_MIN}개 이상 사용되어야 합니다.`
    : !outsideMet
      ? `범위 외 질문 개수가 ${OUTSIDE_QUESTIONS_EXACT}개여야 합니다.`
      : null;
  const errors = Object.fromEntries(
    rows.map((r) => [r.key, rowErrors(r, pageCount)]),
  );
  const hasRowErrors = Object.values(errors).some((e) => e.text || e.pages);
  const dirty = JSON.stringify(rows) !== baseline;
  const canSave =
    editable && dirty && customerMet && outsideMet && !hasRowErrors;
  const displayedRows = [...rows].sort(
    (a, b) => Number(a.kind === 'OUTSIDE') - Number(b.kind === 'OUTSIDE'),
  );

  const patch = (key: string, change: Partial<Row>) => {
    setSaved(false);
    setRows((prev) =>
      prev.map((r) => (r.key === key ? { ...r, ...change } : r)),
    );
  };

  const add = (kind: TestQuestionKind) => {
    setSaved(false);
    setRows((prev) => [
      ...prev,
      {
        key: `new-${nextKey.current++}`,
        id: null,
        kind,
        text: '',
        pages: '',
        enabled: true,
      },
    ]);
  };

  const save = async () => {
    setPending(true);
    setFormError(null);
    setServerErrors({});
    setSaved(false);
    const payload: TestQuestionInput[] = rows.map((r) => ({
      ...(r.id ? { id: r.id } : {}),
      text: r.text.trim(),
      kind: r.kind,
      expectedPages:
        r.kind === 'OUTSIDE'
          ? null // 범위 밖 질문은 기대 페이지를 보내면 400
          : parsePages(r.pages, pageCount).pages,
      enabled: r.enabled,
    }));
    try {
      const result = await knowledgeApi.updateTestQuestions(
        submissionId,
        payload,
      );
      const savedRows = toRows(result.items);
      setRows(savedRows);
      setBaseline(JSON.stringify(savedRows));
      setSaved(true);
      onSaved();
    } catch (e) {
      if (e instanceof ApiError) {
        setFormError(e.message);
        if (e.status === 400)
          setServerErrors(serverRowErrors(e.fieldErrors, rows));
        // 409: 이미 다른 상태·다른 운영자 담당 → 최신 상태로 다시 불러와 편집 가능 여부를 새로 판단
        if (e.status === 409) onSaved();
      } else {
        setFormError('저장하지 못했습니다. 잠시 후 다시 시도해 주세요.');
      }
    } finally {
      setPending(false);
    }
  };

  return (
    <>
      {!editable && !readOnly && (
        <p className="bot-muted kn-question-edit-notice" role="status">
          현재 작업 상태({job.displayStatus})에서는 테스트 질문을 수정할 수
          없습니다. 자료 검토 중·결제 후 보완 검토·검수 중일 때만 수정할 수
          있습니다.
        </p>
      )}

      {header}

      <div id={summaryId} aria-live="polite">
        <p className="bot-muted">
          활성화된 질문 : 고객 질문 (최소 {CUSTOMER_QUESTIONS_MIN}개){' '}
          <JobDetailStatusBadge tone={customerMet ? 'on' : 'warn'}>
            {customerMet ? '충족' : '미충족'}
          </JobDetailStatusBadge>
          {' · '}범위 외 질문 (고정 {OUTSIDE_QUESTIONS_EXACT}개){' '}
          <JobDetailStatusBadge tone={outsideMet ? 'on' : 'warn'}>
            {outsideMet ? '충족' : '미충족'}
          </JobDetailStatusBadge>
        </p>
        {editable && countProblem && (
          <p className="bot-error" role="alert">{countProblem}</p>
        )}
      </div>

      <ul className="kn-qlist">
        {displayedRows.map((row, index) => {
          const outside = row.kind === 'OUTSIDE';
          // 번호는 종류별로 (고객 질문 1~, 범위 밖 질문 1~)
          const ordinal = displayedRows
            .slice(0, index + 1)
            .filter((r) => (r.kind === 'OUTSIDE') === outside).length;
          // 서버가 알려 준 오류가 우선, 없으면 입력 중 화면 검사 (바꾸기 전에는 오류를 띄우지 않음)
          const shown =
            serverErrors[row.key] ?? (dirty ? errors[row.key] : null);
          const textError = shown?.text ?? null;
          const pagesError = shown?.pages ?? null;
          const textId = `q-${row.key}-text`;
          const pagesId = `q-${row.key}-pages`;
          return (
            <li key={row.key} className="kn-qrow">
              <div className="kn-qrow__head">
                <span className={`bot-badge bot-badge--${outside ? 'warn' : 'on'}`}>
                  {outside ? '범위 외' : '고객'} 질문 {ordinal}
                </span>
                {editable ? (
                  <label>
                    <input
                      type="checkbox"
                      checked={row.enabled}
                      disabled={pending}
                      onChange={(e) =>
                        patch(row.key, { enabled: e.target.checked })
                      }
                    />{' '}
                    사용
                  </label>
                ) : (
                  <span>{row.enabled ? '사용' : '꺼짐'}</span>
                )}
                {editable && row.id === null && (
                  <button
                    type="button"
                    className="button kn-question-remove"
                    disabled={pending}
                    onClick={() =>
                      setRows((prev) => prev.filter((r) => r.key !== row.key))
                    }
                  >
                    삭제
                  </button>
                )}
              </div>

              <div className="kn-question-content">
                <label htmlFor={textId} className="kn-qlabel">
                  질문
                </label>
                <span aria-hidden="true">:</span>
                {editable ? (
                  <textarea
                    id={textId}
                    className="kn-textarea"
                    rows={2}
                    value={row.text}
                    disabled={pending}
                    onChange={(e) => patch(row.key, { text: e.target.value })}
                    aria-invalid={Boolean(textError)}
                    aria-describedby={textError ? `${textId}-error` : undefined}
                  />
                ) : (
                  <span id={textId}>{row.text}</span>
                )}
              </div>
              {textError && (
                <p id={`${textId}-error`} className="bot-error" role="alert">
                  {textError}
                </p>
              )}

              <hr className="kn-question-divider" />

              {!outside && (
                <div className="kn-expected-pages">
                  <label htmlFor={pagesId} className="kn-qlabel">
                    기대 페이지
                  </label>
                  <span aria-hidden="true">:</span>
                  {editable ? (
                    <input
                      id={pagesId}
                      className="kn-qpages"
                      type="text"
                      autoComplete="off"
                      placeholder="예: 1~3, 5"
                      value={row.pages}
                      disabled={pending}
                      onChange={(e) =>
                        patch(row.key, { pages: e.target.value })
                      }
                      aria-invalid={Boolean(pagesError)}
                      aria-describedby={
                        pagesError ? `${pagesId}-error` : undefined
                      }
                    />
                  ) : (
                    <span id={pagesId}>{row.pages || '미설정'}</span>
                  )}
                  {(editable || row.pages) && <span>페이지</span>}
                </div>
              )}
              {outside && (
                <p className="bot-muted kn-outside-note">
                  범위 외 질문은 기대 페이지가 없습니다. 자료에 없는 내용을 물어
                  챗봇이 거절하는지 확인합니다.
                </p>
              )}
              {pagesError && (
                <p id={`${pagesId}-error`} className="bot-error" role="alert">
                  {pagesError}
                </p>
              )}
            </li>
          );
        })}
      </ul>

      {editable && (
        <div className="kn-question-actions">
          <button
            type="button"
            className="button"
            disabled={pending}
            onClick={() => add('CUSTOMER')}
          >
            + 고객 질문
          </button>
          <button
            type="button"
            className="button"
            disabled={pending}
            onClick={() => add('OUTSIDE')}
          >
            + 범위 외 질문
          </button>
          <SubmitButton
            type="button"
            pending={pending}
            pendingText="저장 중…"
            disabled={!canSave}
            aria-describedby={summaryId}
            className="button button--primary kn-question-save"
            onClick={() => void save()}
          >
            질문 저장
          </SubmitButton>
        </div>
      )}
      {formError && (
        <p className="bot-error" role="alert">
          {formError}
        </p>
      )}
      {saved && (
        <p className="o05-question-saved" role="status">
          저장했습니다.
          {canRetest(job) && (
            <>
              {' '}질문이 바뀌었으므로 이전 자동 테스트 결과는 현재 질문 기준이 아닙니다.{' '}
              <Link to={generatePath(paths.O07, { jobId: job.id })}>
                생성·자동 테스트 화면에서 재테스트하기
              </Link>
            </>
          )}
        </p>
      )}
    </>
  );
}
