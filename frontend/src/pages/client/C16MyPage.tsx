// C16 회원정보 및 탈퇴 (#70, F-ACC-005·006, API-02-07·08). 탈퇴 신청(API-02-09)은 준비 중
// 바뀐 칸만 보냄 → 저장 후 /me 다시 조회 (헤더의 이름도 바로 바뀜)
// 스타일: 공통 화면 모양(shared/ui/screen.css) + 이 화면의 배치(C16MyPage.css)
import { useState, type FormEvent } from 'react';
import { useAuth } from '../../app/providers/useAuth';
import { apiClient } from '../../shared/api/apiClient';
import { ApiError } from '../../shared/api/ApiError';
import type { MemberView } from '../../shared/types/member';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { WithdrawalSection } from '../../features/account/WithdrawalSection';
import '../../shared/ui/screen.css';
import './C16MyPage.css';

type FieldName = 'email' | 'name' | 'phone';
type Values = Record<FieldName, string>;
type FieldErrors = Partial<Record<FieldName, string>>;

interface FieldInfo {
  name: FieldName;
  label: string;
  type: 'email' | 'text' | 'tel';
  maxLength: number;
  autoComplete: string;
  hint?: string;
}

// 길이 상한은 서버 검증(ProfileUpdateRequest)과 같음
const FIELDS: FieldInfo[] = [
  {
    name: 'email',
    label: '연락받을 이메일',
    type: 'email',
    maxLength: 254,
    autoComplete: 'email',
  },
  {
    name: 'name',
    label: '이름',
    type: 'text',
    maxLength: 100,
    autoComplete: 'name',
  },
  {
    name: 'phone',
    label: '전화번호',
    type: 'tel',
    maxLength: 32,
    autoComplete: 'tel',
    hint: '예) 010-1234-5678',
  },
];

function fromMember(member: MemberView | null): Values {
  return {
    email: member?.email ?? '',
    name: member?.name ?? '',
    phone: member?.phone ?? '',
  };
}

// 처음 값과 달라진 칸만 (앞뒤 공백 제거 후 비교). 안 바뀐 칸은 보내지 않음 → 서버가 그대로 둠
function changedFields(initial: Values, current: Values): Partial<Values> {
  const changed: Partial<Values> = {};
  for (const { name } of FIELDS) {
    const value = current[name].trim();
    if (value !== initial[name]) changed[name] = value;
  }
  return changed;
}

// 서버 fieldErrors → 칸별 메시지 (같은 칸에 여러 개면 첫 번째만)
function toFieldErrors(error: ApiError): FieldErrors {
  const result: FieldErrors = {};
  for (const { field, message } of error.fieldErrors) {
    if (FIELDS.some((info) => info.name === field)) {
      result[field as FieldName] ??= message;
    }
  }
  return result;
}

export function C16MyPage() {
  const { me, reloadMe } = useAuth();
  const [initial, setInitial] = useState<Values>(() => fromMember(me));
  const [values, setValues] = useState<Values>(() => fromMember(me));
  const [pending, setPending] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const changed = changedFields(initial, values);
  const hasChanges = Object.keys(changed).length > 0;

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!hasChanges) return;
    setPending(true);
    setFieldErrors({});
    setFormError(null);
    setNotice(null);
    try {
      const saved = await apiClient.patch<MemberView>('/me/profile', changed);
      const next = fromMember(saved);
      setInitial(next);
      setValues(next);
      setNotice('회원정보를 저장했습니다.');
      await reloadMe(); // 헤더의 이름 등 로그인 정보도 새 값으로
    } catch (error) {
      if (!(error instanceof ApiError)) {
        setFormError('저장하지 못했습니다. 잠시 후 다시 시도해 주세요.');
        return;
      }
      const errors = toFieldErrors(error);
      if (Object.keys(errors).length > 0) {
        setFieldErrors(errors);
      } else {
        setFormError(error.message); // 401·PROFILE_REQUIRED는 apiClient가 처리
      }
    } finally {
      setPending(false);
    }
  };

  return (
    <section className="screen c16">
      <header className="screen__header">
        <div>
          <h1>회원정보</h1>
          <p className="screen__sub">연락받을 정보를 수정할 수 있습니다.</p>
        </div>
      </header>

      {notice && (
        <p className="screen-status" role="status">
          {notice}
        </p>
      )}

      <form
        className="screen-card c16__form"
        onSubmit={(event) => void submit(event)}
      >
        {FIELDS.map((info) => {
          const error = fieldErrors[info.name];
          const hintId = `${info.name}-hint`;
          const errorId = `${info.name}-error`;
          const describedBy =
            [info.hint ? hintId : null, error ? errorId : null]
              .filter(Boolean)
              .join(' ') || undefined;
          return (
            <div
              key={info.name}
              className={`screen-field c16__field--${info.name}`}
            >
              <label htmlFor={info.name}>{info.label}</label>
              <input
                id={info.name}
                name={info.name}
                type={info.type}
                value={values[info.name]}
                onChange={(event) =>
                  setValues((prev) => ({
                    ...prev,
                    [info.name]: event.target.value,
                  }))
                }
                required
                maxLength={info.maxLength}
                autoComplete={info.autoComplete}
                aria-invalid={error ? true : undefined}
                aria-describedby={describedBy}
              />
              {info.hint && (
                <small id={hintId} className="screen-note">
                  {info.hint}
                </small>
              )}
              {error && (
                <small id={errorId} className="screen-error" role="alert">
                  {error}
                </small>
              )}
            </div>
          );
        })}

        {formError && (
          <p className="screen-alert" role="alert">
            {formError}
          </p>
        )}

        <p className="screen__actions">
          <SubmitButton
            pending={pending}
            disabled={!hasChanges}
            pendingText="저장 중…"
          >
            정보 수정 저장
          </SubmitButton>
        </p>
      </form>
      <WithdrawalSection
        withdrawalRequested={me?.status === 'WITHDRAWAL_REQUESTED'}
      />
    </section>
  );
}
