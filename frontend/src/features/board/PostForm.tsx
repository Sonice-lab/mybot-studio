// 공지 작성·수정 (O17, API-10-03·04)
// 작성: /admin/notices/new, 수정: /admin/notices/:postId/edit (현재 값을 불러와 채움)
// 제목 100자·본문 5,000자 이하, 빈 값·공백만 있는 값은 거절. 댓글 허용 기본 켜짐
// 저장·취소 → 목록(O16). 이미 삭제된 글(404)이면 목록으로 돌려보냄
import { useCallback, useState, type FormEvent } from 'react';
import { Link, Navigate, useNavigate } from 'react-router';
import { paths } from '../../app/router/paths';
import { ApiError } from '../../shared/api/ApiError';
import { useLoad } from '../../shared/hooks/useLoad';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { SubmitButton } from '../../shared/ui/SubmitButton';
import { boardApi } from './boardApi';
import { boardErrorMessage, isNotFound } from './boardFormat';
import {
  CONTENT_MAX,
  TITLE_MAX,
  type BoardPostDetail,
  type BoardPostInput,
} from './types';

type FieldErrors = { title?: string; content?: string };

function validate(input: BoardPostInput): FieldErrors {
  const errors: FieldErrors = {};
  if (!input.title.trim()) errors.title = '제목을 입력해 주세요.';
  else if (input.title.length > TITLE_MAX)
    errors.title = `제목은 ${TITLE_MAX}자 이하로 입력해 주세요.`;
  if (!input.content.trim()) errors.content = '본문을 입력해 주세요.';
  else if (input.content.length > CONTENT_MAX)
    errors.content = `본문은 ${CONTENT_MAX.toLocaleString()}자 이하로 입력해 주세요.`;
  return errors;
}

// 서버가 돌려준 필드 오류(400)를 화면 필드에 맞춤
function fromServer(error: ApiError): FieldErrors {
  const errors: FieldErrors = {};
  for (const fe of error.fieldErrors) {
    if (fe.field === 'title') errors.title = fe.message;
    if (fe.field === 'content') errors.content = fe.message;
  }
  return errors;
}

export function PostForm({ postId }: { postId?: string }) {
  if (!postId) return <FormBody />;
  return <EditLoader postId={postId} />;
}

function EditLoader({ postId }: { postId: string }) {
  const load = useCallback(() => boardApi.getPost(postId), [postId]);
  const { state, reload } = useLoad(load, '공지를 불러오지 못했습니다.');

  if (state.status === 'loading') return <LoadingView />;
  if (state.status === 'error') {
    if (state.httpStatus === 404) {
      // 이미 삭제된 글 → 목록으로
      return (
        <Navigate
          to={paths.O16}
          replace
          state={{ notice: '삭제되었거나 없는 글입니다.' }}
        />
      );
    }
    return <ErrorView message={state.message} onRetry={reload} />;
  }
  return <FormBody post={state.data} />;
}

function FormBody({ post }: { post?: BoardPostDetail }) {
  const navigate = useNavigate();
  const [title, setTitle] = useState(post?.title ?? '');
  const [content, setContent] = useState(post?.content ?? '');
  const [commentsEnabled, setCommentsEnabled] = useState(
    post?.commentsEnabled ?? true,
  );
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    const input: BoardPostInput = { title, content, commentsEnabled };
    const errors = validate(input);
    setFieldErrors(errors);
    setError(null);
    if (errors.title || errors.content) return;

    setPending(true);
    try {
      if (post) await boardApi.updatePost(post.id, input);
      else await boardApi.createPost(input);
      navigate(paths.O16, {
        state: {
          notice: post ? '공지를 수정했습니다.' : '공지를 등록했습니다.',
        },
      });
    } catch (failure) {
      if (post && isNotFound(failure)) {
        navigate(paths.O16, {
          state: { notice: '삭제되었거나 없는 글입니다.' },
        });
        return;
      }
      if (failure instanceof ApiError && failure.status === 400) {
        const server = fromServer(failure);
        setFieldErrors(server);
        if (!server.title && !server.content) {
          setError(boardErrorMessage(failure, '입력값을 확인해 주세요.'));
        }
      } else {
        setError(boardErrorMessage(failure, '공지를 저장하지 못했습니다.'));
      }
      setPending(false);
    }
  };

  return (
    <form
      className="board-card"
      onSubmit={(event) => void submit(event)}
      noValidate
    >
      <label className="board-form__field">
        <span className="board-form__label">제목</span>
        <input
          className="board-form__input"
          type="text"
          value={title}
          maxLength={TITLE_MAX}
          aria-invalid={fieldErrors.title ? true : undefined}
          onChange={(event) => setTitle(event.target.value)}
        />
        <span className="board-form__count">
          {title.length}/{TITLE_MAX}
        </span>
        {fieldErrors.title && (
          <p className="board-form__error" role="alert">
            {fieldErrors.title}
          </p>
        )}
      </label>

      <label className="board-form__field">
        <span className="board-form__label">본문</span>
        <textarea
          className="board-form__input"
          rows={12}
          value={content}
          maxLength={CONTENT_MAX}
          aria-invalid={fieldErrors.content ? true : undefined}
          onChange={(event) => setContent(event.target.value)}
        />
        <span className="board-form__count">
          {content.length.toLocaleString()}/{CONTENT_MAX.toLocaleString()}
        </span>
        {fieldErrors.content && (
          <p className="board-form__error" role="alert">
            {fieldErrors.content}
          </p>
        )}
      </label>

      <label className="board-form__field board-form__field--end">
        <input
          type="checkbox"
          checked={commentsEnabled}
          onChange={(event) => setCommentsEnabled(event.target.checked)}
        />{' '}
        댓글 허용
      </label>

      {error && (
        <p className="board-error" role="alert">
          {error}
        </p>
      )}

      <div className="board-actions board-actions--end">
        <SubmitButton pending={pending} pendingText="저장 중…">
          저장
        </SubmitButton>
        <Link className="button" to={paths.O16}>
          취소
        </Link>
      </div>
    </form>
  );
}
