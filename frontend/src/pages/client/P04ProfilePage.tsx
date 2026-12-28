// P04 필수정보 입력 (#26, F-ACC-003, API-02-05)
// 저장 성공 → /me 다시 조회 → status가 ACTIVE가 되면 RequireProfileStep 가드가 C01로 보냄
// (화면에서 직접 이동하지 않음: 가드가 옛 상태로 P04에 되돌리는 순간을 막기 위해)
import { useState, type FormEvent } from 'react';
import { useAuth } from '../../app/providers/useAuth';
import { apiClient } from '../../shared/api/apiClient';
import { ApiError } from '../../shared/api/ApiError';
import type { MemberView } from '../../shared/types/member';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import './P04ProfilePage.css';

type FieldName = 'email' | 'name' | 'phone';
type FieldErrors = Partial<Record<FieldName, string>>;

const FIELD_NAMES: readonly string[] = ['email', 'name', 'phone'];

// 서버 fieldErrors → 칸별 메시지 (같은 칸에 여러 개면 첫 번째만)
function toFieldErrors(error: ApiError): FieldErrors {
  const result: FieldErrors = {};
  for (const { field, message } of error.fieldErrors) {
    if (FIELD_NAMES.includes(field)) {
      result[field as FieldName] ??= message;
    }
  }
  return result;
}

export function P04ProfilePage() {
  const { me, reloadMe } = useAuth();
  // 구글 로그인 이메일을 미리 채움 (연락받을 이메일이 다르면 고칠 수 있음)
  const [email, setEmail] = useState(me?.email ?? '');
  const [name, setName] = useState(me?.name ?? '');
  const [phone, setPhone] = useState(me?.phone ?? '');
  const [pending, setPending] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setPending(true);
    setFieldErrors({});
    setFormError(null);
    try {
      await apiClient.put<MemberView>('/me/profile', {
        email: email.trim(),
        name: name.trim(),
        phone: phone.trim(),
      });
      await reloadMe();
    } catch (error) {
      if (!(error instanceof ApiError)) {
        setFormError('저장하지 못했습니다. 잠시 후 다시 시도해 주세요.');
        return;
      }
      const errors = toFieldErrors(error);
      if (Object.keys(errors).length > 0) {
        setFieldErrors(errors);
      } else {
        setFormError(error.message); // 401은 apiClient가 로그아웃 처리
      }
    } finally {
      setPending(false);
    }
  };

  return (
    <section className="profile-page">
      <h1>필수정보 입력</h1>
      <p>서비스를 이용하려면 연락받을 정보를 입력해 주세요.</p>
      <form className="profile-form" onSubmit={(event) => void submit(event)}>
        <ProfileField
          id="email"
          label="이메일"
          type="email"
          value={email}
          onChange={setEmail}
          maxLength={254}
          autoComplete="email"
          error={fieldErrors.email}
        />
        <ProfileField
          id="name"
          label="이름"
          type="text"
          value={name}
          onChange={setName}
          maxLength={100}
          autoComplete="name"
          error={fieldErrors.name}
        />
        <ProfileField
          id="phone"
          label="전화번호"
          type="tel"
          value={phone}
          onChange={setPhone}
          maxLength={32}
          autoComplete="tel"
          hint="입력 예시: 010-1234-5678 또는 01012345678"
          error={fieldErrors.phone}
        />
        {formError && (
          <p className="profile-form__error" role="alert">
            {formError}
          </p>
        )}
        <SubmitButton pending={pending} pendingText="저장 중…">
          저장
        </SubmitButton>
      </form>
    </section>
  );
}

interface ProfileFieldProps {
  id: FieldName;
  label: string;
  type: 'email' | 'text' | 'tel';
  value: string;
  onChange: (value: string) => void;
  maxLength: number;
  autoComplete: string;
  hint?: string;
  error?: string;
}

// 라벨·입력·안내·오류를 한 묶음으로. 스크린리더가 안내와 오류를 입력칸과 함께 읽도록 aria-describedby 연결
function ProfileField({
  id,
  label,
  type,
  value,
  onChange,
  maxLength,
  autoComplete,
  hint,
  error,
}: ProfileFieldProps) {
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const describedBy =
    [hint ? hintId : null, error ? errorId : null].filter(Boolean).join(' ') ||
    undefined;

  return (
    <div className="profile-form__field">
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        name={id}
        type={type}
        value={value}
        onChange={(event) => onChange(event.target.value)}
        required
        maxLength={maxLength}
        autoComplete={autoComplete}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy}
      />
      {hint && <small id={hintId}>{hint}</small>}
      {error && (
        <p id={errorId} className="profile-form__error">
          {error}
        </p>
      )}
    </div>
  );
}
