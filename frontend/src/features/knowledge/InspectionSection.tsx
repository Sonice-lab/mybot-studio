// O07 검수: 검수 채팅(답변·출처·판정 사유) + 실제 검수 확인 + 최종 승인 (API-05-07·05-08, 화면 설계 10장)
// 검수 질문은 실제 답변과 같은 방식으로 답하지만 고객 토큰을 쓰지 않음. 출처는 운영자에게만 보임
// 대화는 이 화면에만 보관 (새로고침하면 사라짐, 서버에 저장하지 않음)
import { useRef, useState, type FormEvent } from 'react';
import { generatePath, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { ReviewConfirmDialog } from '../production/ReviewConfirmDialog';
import '../production/submissionReview.css';
import { knowledgeApi } from './knowledgeApi';
import {
  INSPECTION_QUESTION_MAX,
  inspectionReasonLabel,
} from './knowledgeFormat';
import { StatusTag } from './StatusTag';
import type { InspectionAnswer, JobDetail } from './types';

interface Turn {
  id: number;
  question: string;
  // undefined = 답변을 기다리는 중
  answer?: InspectionAnswer;
  error?: string;
}

export function InspectionSection({
  job,
  onChanged,
}: {
  job: JobDetail;
  onChanged: () => void;
}) {
  return (
    <article className="bot-card">
      {job.status === 'INSPECTION' ? (
        <>
          <InspectionChat jobId={job.id} />
          <Approve job={job} onChanged={onChanged} />
        </>
      ) : (
        <p className={`bot-muted${job.status === 'TEST_FAILED' ? ' o07-inspection-unavailable' : ''}`} role="status">
          {guide(job.status)}
        </p>
      )}
    </article>
  );
}

// 검수·승인을 할 수 없는 상태의 안내 (화면 설계 10장: 자동 테스트 미통과는 최종 승인 불가)
function guide(status: string): string {
  switch (status) {
    case 'TEST_FAILED':
      return '자동 테스트를 통과하지 못해 검수 및 최종 승인이 불가능합니다.';
    case 'GENERATION_FAILED':
      return '자료 생성에 실패해 검수할 수 없습니다. 다시 생성해 주세요.';
    case 'GENERATING':
    case 'TESTING':
      return '생성과 자동 테스트가 끝나면 검수할 수 있습니다.';
    case 'COMPLETED':
      return '최초 승인이 끝난 작업입니다.';
    default:
      return '자동 테스트를 통과한 뒤에 검수와 최종 승인을 할 수 있습니다.';
  }
}

function InspectionChat({ jobId }: { jobId: string }) {
  const [turns, setTurns] = useState<Turn[]>([]);
  const [value, setValue] = useState('');
  const [sending, setSending] = useState(false);
  const nextId = useRef(1);
  const inputRef = useRef<HTMLTextAreaElement>(null);

  const length = value.trim().length;
  const tooLong = length > INSPECTION_QUESTION_MAX;
  const canSend = !sending && length > 0 && !tooLong;

  const patch = (id: number, change: Partial<Turn>) =>
    setTurns((prev) =>
      prev.map((t) => (t.id === id ? { ...t, ...change } : t)),
    );

  const send = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!canSend) return;
    inputRef.current?.focus({ preventScroll: true });
    const question = value.trim();
    const id = nextId.current++;
    setTurns((prev) => [...prev, { id, question }]);
    setValue('');
    setSending(true);
    try {
      patch(id, { answer: await knowledgeApi.askInspection(jobId, question) });
    } catch (e) {
      patch(id, {
        error:
          e instanceof ApiError
            ? e.message
            : '검수 질문을 보내지 못했습니다. 잠시 후 다시 시도해 주세요.',
      });
    } finally {
      setSending(false);
    }
  };

  return (
    <section aria-labelledby="inspection-chat-title">
      <h3 id="inspection-chat-title">검수 채팅</h3>
      <p className="bot-muted">
        방문자가 물을 만한 질문을 직접 해 보세요. 실제 답변과 같은 방식으로
        답하며, 고객 토큰은 차감되지 않습니다. 출처는 여기서만 보입니다.
      </p>

      <div
        className="kn-chat"
        role="log"
        aria-label="검수 대화"
        aria-busy={sending}
      >
        {turns.length === 0 && (
          <p className="bot-muted">아직 질문이 없습니다.</p>
        )}
        {turns.map((turn) => (
          <div key={turn.id} className="kn-turn">
            <p className="kn-q">
              <span className="kn-sr-only">내 질문: </span>
              {turn.question}
            </p>
            <div className="kn-a">
              <span className="kn-sr-only">답변: </span>
              {turn.error ? (
                <p className="bot-error" role="alert">
                  {turn.error}
                </p>
              ) : turn.answer ? (
                <AnswerView answer={turn.answer} />
              ) : (
                <p className="bot-muted" role="status">
                  답변을 준비하고 있습니다…
                </p>
              )}
            </div>
          </div>
        ))}
      </div>

      <form className="bot-form" onSubmit={(e) => void send(e)}>
        <label htmlFor="inspection-question">검수 질문</label>
        <div className="kn-inspection-input">
          <textarea
            ref={inputRef}
            id="inspection-question"
            className="kn-textarea"
            rows={1}
            value={value}
            onChange={(e) => setValue(e.target.value)}
            onKeyDown={(e) => {
              // Enter 전송, Shift+Enter 줄바꿈. 한글 조합 중 Enter는 글자 확정이라 전송하지 않음
              if (
                e.key === 'Enter' &&
                !e.shiftKey &&
                !e.nativeEvent.isComposing
              ) {
                e.preventDefault();
                e.currentTarget.form?.requestSubmit();
              }
            }}
            aria-invalid={tooLong}
            aria-describedby="inspection-question-help"
          />
          <SubmitButton
            pending={sending}
            pendingText="답변 중…"
            disabled={!canSend}
            className="button button--primary"
          >
            질문하기
          </SubmitButton>
          <p
            id="inspection-question-help"
            className={tooLong ? 'bot-error' : 'bot-muted'}
          >
            {tooLong ? `${INSPECTION_QUESTION_MAX} 자 이하로 줄여 주세요. ` : ''}
            {length}/{INSPECTION_QUESTION_MAX} 자
          </p>
        </div>
      </form>
    </section>
  );
}

function AnswerView({ answer }: { answer: InspectionAnswer }) {
  if (answer.outcome !== 'ANSWERED') {
    const fallback = answer.outcome === 'FALLBACK';
    return (
      <>
        <StatusTag tone="warn">
          {fallback ? '답변 못 함 (근거 부족)' : '오류'}
        </StatusTag>
        <p>{inspectionReasonLabel(answer.reason)}</p>
        {fallback && (
          <p className="bot-muted">
            방문자에게는 이 경우 공식 문의처 안내가 나갑니다.
          </p>
        )}
      </>
    );
  }
  return (
    <>
      <StatusTag tone="on">답변</StatusTag>
      <p className="kn-answer">{answer.answer}</p>
      {answer.sources.length > 0 ? (
        <>
          <p className="kn-sources-title">출처 (운영자 전용)</p>
          <ul className="kn-sources">
            {answer.sources.map((source) => (
              <li key={source.chunkId}>
                <strong>{source.page}쪽</strong>
                {source.title && <span> · {source.title}</span>}
                <p className="bot-muted">{source.excerpt}</p>
              </li>
            ))}
          </ul>
        </>
      ) : (
        <p className="bot-muted">출처가 없습니다.</p>
      )}
    </>
  );
}

function Approve({
  job,
  onChanged,
}: {
  job: JobDetail;
  onChanged: () => void;
}) {
  const navigate = useNavigate();
  const approvalDialog = useRef<HTMLDialogElement>(null);
  const [confirmed, setConfirmed] = useState(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const approve = async () => {
    setPending(true);
    setError(null);
    try {
      await knowledgeApi.approve(job.id);
      // 화면 설계 O07: 최종 승인 → O03(작업 상세)
      void navigate(generatePath(paths.O03, { jobId: job.id }));
    } catch (e) {
      // 409: 테스트 미통과·다른 운영자 담당·이미 바뀐 상태 → 서버 문구를 보여 주고 최신 상태로 다시 불러옴
      setError(
        e instanceof ApiError
          ? e.message
          : '승인하지 못했습니다. 잠시 후 다시 시도해 주세요.',
      );
      setConfirmed(false);
      onChanged();
    } finally {
      setPending(false);
    }
  };

  return (
    <section className="kn-approve" aria-labelledby="approve-title">
      <h3 id="approve-title">최종 승인</h3>
      <p className="bot-muted">
        승인하면 챗봇이 켜지고 설치 코드를 쓸 수 있게 됩니다. 기본 토큰 100개는
        챗봇당 한 번만 지급됩니다.
      </p>
      {error && (
        <p className="bot-error" role="alert">
          {error}
        </p>
      )}
      <div className="kn-approve-actions">
        <label>
          <input
            type="checkbox"
            checked={confirmed}
            disabled={pending}
            onChange={(e) => setConfirmed(e.target.checked)}
          />{' '}
          위 검수 채팅 등으로 실제 답변을 직접 확인했습니다.
        </label>
        <button
          type="button"
          className="button button--primary"
          disabled={!confirmed || pending}
          onClick={() => approvalDialog.current?.showModal()}
        >
          {pending ? '승인 중…' : '최종 승인'}
        </button>
      </div>
      <ReviewConfirmDialog
        dialog={approvalDialog}
        title="최종 승인하시겠습니까?"
        message="승인하면 되돌릴 수 없습니다."
        confirmLabel="승인"
        onConfirm={() => void approve()}
      />
    </section>
  );
}
