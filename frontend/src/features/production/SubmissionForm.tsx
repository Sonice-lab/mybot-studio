// C05 자료 제출·재제출 폼 (F-APP-003·005, API-03-05)
// 오류가 나도 입력값(파일 포함)은 그대로 유지. 제출 성공 시 상담방(C04)으로 이동
import { useEffect, useRef, useState } from 'react';
import { generatePath, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import {
  MAX_QUESTION_LENGTH,
  MIN_QUESTIONS,
  SubmissionQuestionList,
  type QuestionRow,
} from './SubmissionQuestionList';
import {
  submissionApi,
  type SubmissionJob,
  type SubmissionView,
} from './submissionApi';
import './submission.css';

const MAX_FILE_BYTES = 20 * 1024 * 1024;
const MAX_SITE_NAME = 200;
const MAX_CONTACT_TEXT = 500;
const MAX_CONTACT_URL = 2048;

const FILE_HELP = '파일 크기는 최대 20MB입니다.';
const INVALID_PDF_SUMMARY =
  '제출한 PDF를 확인할 수 없습니다. PDF 파일 항목을 확인해 주세요.';
const INVALID_PDF_DETAIL =
  '텍스트를 복사할 수 있는 100쪽 이하의 PDF만 읽을 수 있습니다. 스캔 이미지 PDF와 암호화된 PDF는 제출할 수 없습니다.';
const TOO_LARGE_DETAIL =
  '파일의 크기가 20MB를 초과했습니다. 다시 선택해 주세요.';
const TEMPORARY_FAILURE =
  '일시적으로 PDF를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.';
const SUMMARY_ID = 'c05-form-error';

type Errors = {
  file?: string;
  siteName?: string;
  contactText?: string;
  contactUrl?: string;
  contact?: string;
  questions?: string;
  // 질문 행의 key별 오류
  rows: Record<number, string>;
};

let nextRowKey = 0;
function makeRow(text = ''): QuestionRow {
  nextRowKey += 1;
  return { key: nextRowKey, text };
}

// 재제출이면 직전 고객 질문을 채우고, 5개 미만이면 빈 칸으로 5개를 맞춤
function initialRows(previous: SubmissionView | null): QuestionRow[] {
  const texts =
    previous?.testQuestions
      .filter((question) => question.kind === 'CUSTOMER')
      .map((question) => question.text) ?? [];
  const rows = texts.map((text) => makeRow(text));
  while (rows.length < MIN_QUESTIONS) rows.push(makeRow());
  return rows;
}

function isHttpUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return (
      (url.protocol === 'http:' || url.protocol === 'https:') &&
      url.hostname !== ''
    );
  } catch {
    return false;
  }
}

function fileError(file: File | null): string | undefined {
  if (!file) return 'PDF 파일을 선택해 주세요.';
  if (!file.name.toLowerCase().endsWith('.pdf'))
    return 'PDF 파일(.pdf)만 제출할 수 있습니다.';
  if (file.size > MAX_FILE_BYTES)
    return TOO_LARGE_DETAIL;
  if (file.size === 0) return '비어 있는 파일은 제출할 수 없습니다.';
  return undefined;
}

function errorCount(errors: Errors): number {
  const { rows, ...rest } = errors;
  return Object.values(rest).filter(Boolean).length + Object.keys(rows).length;
}

function hasErrors(errors: Errors): boolean {
  return errorCount(errors) > 0;
}

const INVALID_INPUT_SUMMARY = '잘못된 입력 항목이 있습니다. 다시 확인해 주세요.';

interface Props {
  job: SubmissionJob;
  // 서버가 작업 상태가 바뀌었다고 알려 줄 때 (409). 안내와 재조회는 화면(페이지)이 맡음
  onInvalidState: () => void;
}

export function SubmissionForm({ job, onInvalidState }: Props) {
  const navigate = useNavigate();
  const previous = job.latestSubmission;
  const resubmit = previous !== null;

  const [file, setFile] = useState<File | null>(null);
  const [siteName, setSiteName] = useState(previous?.siteName ?? '');
  const [contactText, setContactText] = useState(previous?.contactText ?? '');
  const [contactUrl, setContactUrl] = useState(previous?.contactUrl ?? '');
  const [rows, setRows] = useState<QuestionRow[]>(() => initialRows(previous));
  const [errors, setErrors] = useState<Errors>({ rows: {} });
  const [formError, setFormError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  // 입력칸이 잠겨 있지 않을 때 첫 오류 칸으로 포커스를 옮김
  const focusId = useRef<string | null>(null);
  useEffect(() => {
    if (!focusId.current || pending) return;
    document.getElementById(focusId.current)?.focus();
    focusId.current = null;
  }, [errors, formError, pending]);

  const firstErrorId = (found: Errors): string => {
    if (found.file) return 'c05-file';
    if (found.siteName) return 'c05-site-name';
    if (found.contactText || found.contact) return 'c05-contact-text';
    if (found.contactUrl) return 'c05-contact-url';
    const errorRow = rows.find((row) => found.rows[row.key]);
    if (errorRow) return `c05-question-${errorRow.key}`;
    if (found.questions) {
      const empty = rows.find((row) => !row.text.trim()) ?? rows[0];
      if (empty) return `c05-question-${empty.key}`;
    }
    return SUMMARY_ID;
  };

  const clearError = (name: Exclude<keyof Errors, 'rows'>) =>
    setErrors((current) =>
      current[name] ? { ...current, [name]: undefined } : current,
    );

  const validate = (): Errors => {
    const next: Errors = { rows: {} };
    next.file = fileError(file);

    const name = siteName.trim();
    if (!name) next.siteName = '사이트명을 입력해 주세요.';
    else if (name.length > MAX_SITE_NAME)
      next.siteName = `사이트명은 ${MAX_SITE_NAME} 자 이하로 입력해 주세요.`;

    const text = contactText.trim();
    const url = contactUrl.trim();
    if (text.length > MAX_CONTACT_TEXT)
      next.contactText = `문의처 안내 문구는 ${MAX_CONTACT_TEXT} 자 이하로 입력해 주세요.`;
    if (url) {
      if (url.length > MAX_CONTACT_URL)
        next.contactUrl = `문의처 주소는 ${MAX_CONTACT_URL} 자 이하로 입력해 주세요.`;
      else if (!isHttpUrl(url))
        next.contactUrl =
          '문의처 주소는 http:// 또는 https://로 시작하는 주소여야 합니다.';
    }
    if (!text && !url)
      next.contact = '공식 문의처(안내 문구 또는 주소)를 하나 이상 입력해 주세요.';

    const filled = rows.filter((row) => row.text.trim());
    if (filled.length < MIN_QUESTIONS)
      next.questions = `테스트 질문을 ${MIN_QUESTIONS}개 이상 입력해 주세요. (현재 ${filled.length}/${MIN_QUESTIONS} 개)`;
    rows.forEach((row) => {
      if (row.text.trim().length > MAX_QUESTION_LENGTH)
        next.rows[row.key] = `질문은 ${MAX_QUESTION_LENGTH} 자 이하로 입력해 주세요.`;
    });
    return next;
  };

  // 서버 400 fieldErrors → 입력 칸별 오류. 질문 인덱스는 보낸(빈 칸 제외) 목록 기준이라 행 key로 되돌림
  const applyServerErrors = (error: ApiError, sentKeys: number[]) => {
    const next: Errors = { rows: {} };
    const leftover: string[] = [];
    for (const item of error.fieldErrors) {
      const match = /^testQuestions\[(\d+)\]/.exec(item.field);
      if (match) {
        const key = sentKeys[Number(match[1])];
        if (key !== undefined) next.rows[key] = item.message;
        else leftover.push(item.message);
      } else if (item.field === 'file') next.file = item.message;
      else if (item.field === 'siteName') next.siteName = item.message;
      else if (item.field === 'contactText') next.contactText = item.message;
      else if (item.field === 'contactUrl' || item.field === 'contactUrlValid')
        next.contactUrl = item.message;
      else if (item.field === 'contactProvided') next.contact = item.message;
      else if (item.field === 'testQuestions') next.questions = item.message;
      else leftover.push(item.message);
    }
    const summary =
      leftover.length > 0
        ? leftover.join(' ')
        : hasErrors(next)
          ? INVALID_INPUT_SUMMARY
          : error.message;
    return { next, summary };
  };

  const handleError = (error: unknown, sentKeys: number[]) => {
    if (!(error instanceof ApiError)) {
      setFormError(TEMPORARY_FAILURE);
      focusId.current = SUMMARY_ID;
      return;
    }
    if (error.code === 'VALIDATION_FAILED') {
      const { next, summary } = applyServerErrors(error, sentKeys);
      setErrors(next);
      setFormError(summary);
      focusId.current = hasErrors(next) ? firstErrorId(next) : SUMMARY_ID;
    } else if (error.code === 'INVALID_PDF') {
      setErrors({ rows: {}, file: INVALID_PDF_DETAIL });
      setFormError(INVALID_PDF_SUMMARY);
      focusId.current = 'c05-file';
    } else if (error.status === 413 || error.code === 'PAYLOAD_TOO_LARGE') {
      setErrors({ rows: {}, file: TOO_LARGE_DETAIL });
      focusId.current = 'c05-file';
    } else if (error.status === 409 || error.code === 'INVALID_STATE') {
      onInvalidState();
    } else if (
      error.status === 503 ||
      error.status === 0 ||
      error.code === 'SERVICE_UNAVAILABLE' ||
      error.code === 'NETWORK_ERROR'
    ) {
      setFormError(TEMPORARY_FAILURE);
      focusId.current = SUMMARY_ID;
    } else {
      setFormError(error.message);
      focusId.current = SUMMARY_ID;
    }
  };

  const submit = async () => {
    if (pending) return;
    setFormError(null);
    const found = validate();
    setErrors(found);
    if (hasErrors(found) || !file) {
      setFormError(INVALID_INPUT_SUMMARY);
      focusId.current = firstErrorId(found);
      return;
    }

    const sentKeys: number[] = [];
    const questions: string[] = [];
    rows.forEach((row) => {
      const text = row.text.trim();
      if (text) {
        sentKeys.push(row.key);
        questions.push(text);
      }
    });

    setPending(true);
    try {
      const result = await submissionApi.submit(job.id, file, {
        siteName: siteName.trim(),
        contactText: contactText.trim() || null,
        contactUrl: contactUrl.trim() || null,
        testQuestions: questions,
      });
      // 뒤로 가기로 제출 화면에 돌아와 다시 보내지 않도록 기록을 교체
      navigate(generatePath(paths.C04, { roomId: result.roomId }), {
        replace: true,
      });
    } catch (error) {
      handleError(error, sentKeys);
      setPending(false);
    }
  };

  const clearRowError = (key: number) =>
    setErrors((current) => {
      if (!(key in current.rows)) return current;
      const rest = { ...current.rows };
      delete rest[key];
      return { ...current, rows: rest };
    });

  const updateRow = (text: string, key: number) => {
    setRows((current) =>
      current.map((row) => (row.key === key ? { ...row, text } : row)),
    );
    clearRowError(key);
  };

  const removeRow = (key: number) => {
    setRows((current) => current.filter((row) => row.key !== key));
    clearRowError(key);
  };

  return (
    <form
      className="c05-form"
      noValidate
      onKeyDown={(event) => {
        if (event.key === 'Enter' && !event.nativeEvent.isComposing && event.target instanceof HTMLInputElement) {
          event.preventDefault();
        }
      }}
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      {resubmit && previous && (
        <p className="c05-note">
          직전 제출: v{previous.version} · {previous.fileName} ·{' '}
          {previous.pageCount} 페이지. 이전 입력값을 채워 두었습니다. PDF 파일은
          다시 선택해 주세요.
        </p>
      )}

      <div className="c05-field">
        <label className="c05-label" htmlFor="c05-file">
          PDF 파일
        </label>
        <p id="c05-file-help" className="c05-help">
          {FILE_HELP}
        </p>
        <input
          id="c05-file"
          className="c05-input"
          type="file"
          accept="application/pdf,.pdf"
          disabled={pending}
          aria-invalid={errors.file ? true : undefined}
          aria-describedby={
            errors.file ? 'c05-file-help c05-file-error' : 'c05-file-help'
          }
          onChange={(event) => {
            const selected = event.target.files?.[0] ?? null;
            setFile(selected);
            setErrors((current) => ({
              ...current,
              file: selected ? fileError(selected) : undefined,
            }));
          }}
        />
        <div className="c05-field-feedback">
          {errors.file && (
            <p id="c05-file-error" className="c05-error">{errors.file}</p>
          )}
        </div>
      </div>

      <div className="c05-field">
        <label className="c05-label" htmlFor="c05-site-name">
          사이트명
        </label>
        <input
          id="c05-site-name"
          className="c05-input"
          type="text"
          value={siteName}
          maxLength={MAX_SITE_NAME}
          disabled={pending}
          aria-invalid={errors.siteName ? true : undefined}
          aria-describedby={errors.siteName ? 'c05-site-name-error' : undefined}
          onChange={(event) => {
            setSiteName(event.target.value);
            clearError('siteName');
          }}
        />
        {errors.siteName && (
          <p id="c05-site-name-error" className="c05-error">
            {errors.siteName}
          </p>
        )}
      </div>

      <div className="c05-field">
        <div className="c05-question-heading">
          <div id="c05-contact-title" className="c05-label">공식 문의처</div>
          {errors.contact && (
            <p id="c05-contact-error" className="c05-error" role="alert">
              {errors.contact}
            </p>
          )}
        </div>
        <p id="c05-contact-help" className="c05-help">
          챗봇이 대답 불가능한 경우에 연결합니다. <strong>최소 한 항목 이상</strong> 입력해 주세요.
        </p>
        <fieldset
          className="c05-fieldset"
          aria-labelledby="c05-contact-title"
          aria-describedby={errors.contact ? 'c05-contact-help c05-contact-error' : 'c05-contact-help'}
        >
          <div className="c05-field">
            <label className="c05-label" htmlFor="c05-contact-text">
              문의처 안내 문구 <span className="c05-label-detail">(전화번호 포함 가능)</span>
            </label>
            <input
              id="c05-contact-text"
              className="c05-input"
              type="text"
              value={contactText}
              maxLength={MAX_CONTACT_TEXT}
              disabled={pending}
              aria-invalid={errors.contactText || errors.contact ? true : undefined}
              aria-describedby={
                errors.contactText ? 'c05-contact-text-error' : undefined
              }
              onChange={(event) => {
                setContactText(event.target.value);
                setErrors((current) =>
                  current.contactText || current.contact
                    ? { ...current, contactText: undefined, contact: undefined }
                    : current,
                );
              }}
            />
            {errors.contactText && (
              <p id="c05-contact-text-error" className="c05-error">
                {errors.contactText}
              </p>
            )}
          </div>
          <div className="c05-field">
            <label className="c05-label" htmlFor="c05-contact-url">
              문의처 주소 (http:// 또는 https://)
            </label>
            <input
              id="c05-contact-url"
              className="c05-input"
              type="text"
              inputMode="url"
              value={contactUrl}
              maxLength={MAX_CONTACT_URL}
              disabled={pending}
              aria-invalid={errors.contactUrl || errors.contact ? true : undefined}
              aria-describedby={
                errors.contactUrl ? 'c05-contact-url-error' : undefined
              }
              onChange={(event) => {
                setContactUrl(event.target.value);
                setErrors((current) =>
                  current.contactUrl || current.contact
                    ? { ...current, contactUrl: undefined, contact: undefined }
                    : current,
                );
              }}
            />
            {errors.contactUrl && (
              <p id="c05-contact-url-error" className="c05-error">
                {errors.contactUrl}
              </p>
            )}
          </div>
        </fieldset>
      </div>

      <SubmissionQuestionList
        rows={rows}
        disabled={pending}
        listError={errors.questions}
        rowErrors={errors.rows}
        onChange={updateRow}
        onAdd={() => setRows((current) => [...current, makeRow()])}
        onRemove={removeRow}
      />

      {formError && (
        <p id={SUMMARY_ID} className="c05-summary" role="alert" tabIndex={-1}>
          {formError}
        </p>
      )}

      <SubmitButton
        type="submit"
        className="button c05-submit"
        pending={pending}
        pendingText="제출 중…"
      >
        {resubmit ? '재제출하기' : '제출하기'}
      </SubmitButton>
    </form>
  );
}
