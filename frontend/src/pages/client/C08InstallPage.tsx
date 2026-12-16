// C08 설치 코드 및 도메인 (#103, F-BOT-002·F-BOT-003, API-06-03~06-06)
// 설치 코드 복사 + 허용 도메인(origin) 등록·삭제. 챗봇은 등록한 사이트에서만 보임
// origin 형식 검사는 서버가 함 (scheme/host/port 정확히, 와일드카드 불가 → 400 INVALID_ORIGIN)
import { useCallback, useState, type FormEvent } from 'react';
import { generatePath, Link, useParams } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { BotTabs } from '../../features/chatbot/BotTabs';
import { chatbotApi } from '../../features/chatbot/chatbotApi';
import { ConfirmAction } from '../../features/chatbot/ConfirmAction';
import { CopyButton } from '../../features/chatbot/CopyButton';
import '../../features/chatbot/chatbot.css';

export function C08InstallPage() {
  const { botId = '' } = useParams();
  // 설치 코드와 도메인 목록은 동시에 요청
  const load = useCallback(async () => {
    const [installation, origins] = await Promise.all([
      chatbotApi.getInstallation(botId),
      chatbotApi.listOrigins(botId),
    ]);
    return { installation, origins: origins.items };
  }, [botId]);
  const { state, reload, update } = useLoad(
    load,
    '설치 정보를 불러오지 못했습니다.',
  );

  return (
    <section className="bot-page">
      <p>
        <Link to={generatePath(paths.C07, { botId })}>← 챗봇 상세</Link>
      </p>
      <header className="bot-page__header">
        <h1>설치 코드 및 도메인</h1>
      </header>
      <BotTabs botId={botId} />

      {state.status === 'loading' && <LoadingView />}
      {state.status === 'error' && (
        <ErrorView message={state.message} onRetry={reload} />
      )}
      {state.status === 'ready' && (
        <>
          <article className="bot-card">
            <h2>1. 설치 코드</h2>
            <p className="bot-muted">
              아래 코드를 챗봇을 보여 줄 페이지의 <code>&lt;/body&gt;</code>{' '}
              바로 앞에 붙여 넣으세요. 개발자에게 맡길 때는 이 코드를 그대로
              전달하면 됩니다.
            </p>
            <pre className="bot-code" tabIndex={0} aria-label="설치 코드">
              <code>{state.data.installation.scriptCode}</code>
            </pre>
            <p>
              <CopyButton
                text={state.data.installation.scriptCode}
                label="설치 코드 복사"
                className="button button--primary"
              />
            </p>
            <p className="bot-muted">
              공개 ID: <code>{state.data.installation.publicId}</code>
            </p>
          </article>

          <article className="bot-card">
            <h2>2. 허용 도메인</h2>
            <p className="bot-muted">
              등록한 사이트에서만 챗봇이 나타납니다. 주소는{' '}
              <code>https://shop.example.com</code>처럼 http(s)부터 정확히 적고,
              포트가 있으면 <code>:8080</code>까지 적어 주세요. <code>*</code>를
              쓴 주소(와일드카드)는 등록할 수 없습니다.
            </p>
            <OriginManager
              botId={botId}
              origins={state.data.origins}
              onChanged={(origins) => update({ ...state.data, origins })}
            />
          </article>
        </>
      )}
    </section>
  );
}

interface OriginManagerProps {
  botId: string;
  origins: { id: string; origin: string }[];
  onChanged: (origins: { id: string; origin: string }[]) => void;
}

function OriginManager({ botId, origins, onChanged }: OriginManagerProps) {
  const [value, setValue] = useState('');
  const [adding, setAdding] = useState(false);
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const messageOf = (e: unknown, fallback: string) =>
    e instanceof ApiError ? e.message : fallback;

  const add = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const origin = value.trim();
    if (!origin) {
      setError('허용할 사이트 주소를 입력해 주세요.');
      return;
    }
    setAdding(true);
    setError(null);
    try {
      const created = await chatbotApi.addOrigin(botId, origin);
      onChanged([...origins, created]);
      setValue('');
    } catch (e) {
      setError(
        messageOf(
          e,
          '도메인을 등록하지 못했습니다. 잠시 후 다시 시도해 주세요.',
        ),
      );
    } finally {
      setAdding(false);
    }
  };

  const remove = async (originId: string) => {
    setDeletingId(originId);
    setError(null);
    try {
      await chatbotApi.deleteOrigin(botId, originId);
      onChanged(origins.filter((item) => item.id !== originId));
    } catch (e) {
      setError(
        messageOf(
          e,
          '도메인을 삭제하지 못했습니다. 잠시 후 다시 시도해 주세요.',
        ),
      );
    } finally {
      setDeletingId(null);
    }
  };

  return (
    <>
      {origins.length === 0 ? (
        <EmptyView message="등록된 도메인이 없습니다. 도메인을 등록하기 전에는 어느 사이트에서도 챗봇이 보이지 않습니다." />
      ) : (
        <ul className="bot-origins">
          {origins.map((item) => (
            <li key={item.id} className="bot-origins__item">
              <code>{item.origin}</code>
              <ConfirmAction
                label="삭제"
                ariaLabel={`${item.origin} 삭제`}
                warning="삭제하면 이 사이트에서 챗봇이 사라집니다."
                confirmLabel="삭제 확인"
                pending={deletingId === item.id}
                onConfirm={() => void remove(item.id)}
              />
            </li>
          ))}
        </ul>
      )}

      <form className="bot-form" onSubmit={(e) => void add(e)} noValidate>
        <label htmlFor="origin-input">허용할 사이트 주소</label>
        <div className="bot-form__row">
          <input
            id="origin-input"
            type="text"
            inputMode="url"
            autoComplete="off"
            placeholder="https://shop.example.com"
            value={value}
            onChange={(e) => setValue(e.target.value)}
            aria-invalid={error !== null}
            aria-describedby={error ? 'origin-error' : undefined}
          />
          <SubmitButton pending={adding} pendingText="등록 중…">
            등록
          </SubmitButton>
        </div>
        {error && (
          <p id="origin-error" className="bot-error" role="alert">
            {error}
          </p>
        )}
      </form>
    </>
  );
}
