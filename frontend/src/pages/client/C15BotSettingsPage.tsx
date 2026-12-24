// C15 챗봇 설정 (#83, F-BOT-007, API-06-08)
// 사이트명·챗봇 이름·대표 색상·환영 문구·공식 문의처를 고치고, 저장하면 챗봇 상세(C07)로 돌아간다.
// 서버가 새 설정으로 바꾸면 방문자에게는 다음 질문부터(환영 문구·색상은 위젯을 새로 열 때부터) 보인다.
// 입력 검증은 서버가 최종 판단하고, 여기서는 빠른 안내용으로 같은 규칙을 먼저 확인한다.
import {
  useCallback,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react';
import { generatePath, Link, useNavigate, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { BotTabs } from '../../features/chatbot/BotTabs';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { botTitle, isIssued } from '../../features/chatbot/chatbotFormat';
import type { BotView } from '../../features/chatbot/types';
import '../../features/chatbot/chatbot.css';

const DEFAULT_COLOR = '#2563eb';
const HEX_COLOR = /^#[0-9a-fA-F]{6}$/;

// 서버 컬럼 길이와 같은 상한 (BotSettingsRequest)
const LIMIT = {
  siteName: 200,
  botName: 100,
  welcome: 500,
  contactText: 500,
  contactUrl: 2048,
} as const;

interface FormValues {
  siteName: string;
  botName: string;
  color: string;
  welcome: string;
  contactText: string;
  contactUrl: string;
}

type FormErrors = Partial<Record<keyof FormValues | 'contact', string>>;

function toForm(bot: BotView): FormValues {
  return {
    siteName: bot.siteName ?? '',
    botName: bot.botName ?? '',
    color: bot.color && HEX_COLOR.test(bot.color) ? bot.color : DEFAULT_COLOR,
    welcome: bot.welcome ?? '',
    contactText: bot.contactText ?? '',
    contactUrl: bot.contactUrl ?? '',
  };
}

function isAbsoluteHttpUrl(value: string): boolean {
  try {
    const url = new URL(value);
    return (url.protocol === 'http:' || url.protocol === 'https:') && !!url.host;
  } catch {
    return false;
  }
}

function validate(values: FormValues): FormErrors {
  const errors: FormErrors = {};
  const required: [keyof typeof LIMIT, string][] = [
    ['siteName', '사이트 이름'],
    ['botName', '챗봇 이름'],
    ['welcome', '환영 문구'],
  ];
  for (const [key, label] of required) {
    const value = values[key].trim();
    if (!value) errors[key] = `${label}을(를) 입력해 주세요.`;
    else if (value.length > LIMIT[key]) {
      errors[key] = `${label}은(는) ${LIMIT[key]} 자 이하로 입력해 주세요.`;
    }
  }
  if (!HEX_COLOR.test(values.color)) {
    errors.color = '대표 색상을 다시 선택해 주세요.';
  }
  const text = values.contactText.trim();
  const url = values.contactUrl.trim();
  if (text.length > LIMIT.contactText) {
    errors.contactText = `문의처 안내 문구는 ${LIMIT.contactText} 자 이하로 입력해 주세요.`;
  }
  if (url.length > LIMIT.contactUrl) {
    errors.contactUrl = `문의처 주소는 ${LIMIT.contactUrl} 자 이하로 입력해 주세요.`;
  } else if (url && !isAbsoluteHttpUrl(url)) {
    errors.contactUrl =
      '문의처 주소는 https://로 시작하는 전체 주소로 입력해 주세요.';
  }
  if (!text && !url) {
    errors.contact = '문의처 안내 문구와 문의처 주소 중 하나는 입력해 주세요.';
  }
  return errors;
}

export function C15BotSettingsPage() {
  const { botId = '' } = useParams();
  const load = useCallback(() => chatbotApi.get(botId), [botId]);
  const { state, reload } = useLoad(load, '챗봇 정보를 불러오지 못했습니다.');

  return (
    <section className="bot-page">
      <p>
        <Link to={generatePath(paths.C07, { botId })}>← 챗봇 상세</Link>
      </p>
      <header className="bot-page__header">
        <h1>표시 설정</h1>
        {state.status === 'ready' && (
          <p className="bot-muted">{botTitle(state.data)}</p>
        )}
      </header>
      <BotTabs botId={botId} />

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView
          message={
            state.httpStatus === 404
              ? '챗봇을 찾을 수 없습니다.'
              : state.message
          }
          onRetry={state.httpStatus === 404 ? undefined : reload}
        />
      )}
      {state.status === 'ready' &&
        (isIssued(state.data) ? (
          <SettingsForm bot={state.data} />
        ) : (
          <p className="bot-notice" role="status">
            승인이 끝난 챗봇만 표시 설정을 고칠 수 있습니다.
          </p>
        ))}
    </section>
  );
}

function SettingsForm({ bot }: { bot: BotView }) {
  const navigate = useNavigate();
  const [values, setValues] = useState<FormValues>(() => toForm(bot));
  const [errors, setErrors] = useState<FormErrors>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const set = (key: keyof FormValues) => (value: string) =>
    setValues((prev) => ({ ...prev, [key]: value }));

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const found = validate(values);
    setErrors(found);
    setServerError(null);
    if (Object.keys(found).length > 0) return;

    setSaving(true);
    try {
      // 문의처는 빈 값이면 지우기("")로 보냄. 같은 값이면 서버가 새 설정을 만들지 않음
      await chatbotApi.updateSettings(bot.id, {
        siteName: values.siteName.trim(),
        botName: values.botName.trim(),
        color: values.color,
        welcome: values.welcome.trim(),
        contactText: values.contactText.trim(),
        contactUrl: values.contactUrl.trim(),
      });
      void navigate(generatePath(paths.C07, { botId: bot.id }));
    } catch (e) {
      setServerError(
        e instanceof ApiError
          ? e.message
          : '설정을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.',
      );
      setSaving(false);
    }
  };

  return (
    <article className="bot-card">
      <p className="bot-muted">
        저장하면 방문자가 다음 질문을 할 때부터 새 설정이 적용됩니다. 이미 열려
        있는 챗봇 창의 환영 문구와 색상은 새로 열 때 바뀝니다.
      </p>
      <form
        className="bot-form bot-settings"
        onSubmit={(e) => void submit(e)}
        noValidate
      >
        <Field
          id="site-name"
          label="사이트 이름"
          error={errors.siteName}
          value={values.siteName}
          maxLength={LIMIT.siteName}
          onChange={set('siteName')}
        />
        <Field
          id="bot-name"
          label="챗봇 이름"
          error={errors.botName}
          value={values.botName}
          maxLength={LIMIT.botName}
          onChange={set('botName')}
        />

        <div className="bot-settings__field">
          <label htmlFor="bot-color">대표 색상</label>
          <div className="bot-settings__color">
            <input
              id="bot-color"
              type="color"
              value={values.color}
              onChange={(e) => set('color')(e.target.value)}
              aria-invalid={errors.color !== undefined}
              aria-describedby={errors.color ? 'bot-color-error' : undefined}
            />
            <code>{values.color.toUpperCase()}</code>
          </div>
          {errors.color && (
            <p id="bot-color-error" className="bot-error" role="alert">
              {errors.color}
            </p>
          )}
        </div>

        <Field
          id="bot-welcome"
          label="환영 문구"
          multiline
          error={errors.welcome}
          value={values.welcome}
          maxLength={LIMIT.welcome}
          onChange={set('welcome')}
        />

        <fieldset className="bot-settings__contact">
          <legend>공식 문의처</legend>
          <p className="bot-muted">
            챗봇이 답하지 못할 때 방문자에게 보여 줍니다. 안내 문구와 주소 중
            하나 이상 필요합니다.
          </p>
          <Field
            id="contact-text"
            label="안내 문구 (예: 고객센터 1588-0000)"
            error={errors.contactText}
            value={values.contactText}
            maxLength={LIMIT.contactText}
            onChange={set('contactText')}
          />
          <Field
            id="contact-url"
            label="문의 주소 (예: https://shop.example.com/contact)"
            inputMode="url"
            error={errors.contactUrl}
            value={values.contactUrl}
            maxLength={LIMIT.contactUrl}
            onChange={set('contactUrl')}
          />
          {errors.contact && (
            <p className="bot-error" role="alert">
              {errors.contact}
            </p>
          )}
        </fieldset>

        {serverError && (
          <p className="bot-error" role="alert">
            {serverError}
          </p>
        )}
        <div className="bot-settings__actions">
          <SubmitButton pending={saving} pendingText="저장 중…">
            저장
          </SubmitButton>
          <Link
            className="button"
            to={generatePath(paths.C07, { botId: bot.id })}
          >
            취소
          </Link>
        </div>
      </form>
    </article>
  );
}

interface FieldProps {
  id: string;
  label: string;
  value: string;
  maxLength: number;
  error?: string;
  multiline?: boolean;
  inputMode?: 'url';
  onChange: (value: string) => void;
}

function Field({
  id,
  label,
  value,
  maxLength,
  error,
  multiline,
  inputMode,
  onChange,
}: FieldProps) {
  const common = {
    id,
    value,
    // 서버 상한을 넘겨 입력하지 못하게 막지는 않고(붙여넣기 안내를 위해) 오류로 알려 줌
    onChange: (e: ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
      onChange(e.target.value),
    'aria-invalid': error !== undefined,
    'aria-describedby': error ? `${id}-error` : undefined,
    autoComplete: 'off',
  };
  return (
    <div className="bot-settings__field">
      <label htmlFor={id}>{label}</label>
      {multiline ? (
        <textarea {...common} rows={3} />
      ) : (
        <input {...common} type="text" inputMode={inputMode} />
      )}
      <p className="bot-muted bot-settings__count">
        {value.trim().length} / {maxLength} 자
      </p>
      {error && (
        <p id={`${id}-error`} className="bot-error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
