// 공지 목록 (C18·O16 공용). 한 페이지 10건, 번호 버튼(최대 5개)과 이전·다음, 제목 검색 (API-10-01, 번호 페이지 방식)
// 페이지 번호와 검색어는 주소의 ?page=, ?q= 로 관리해 새로고침·뒤로 가기에서도 유지됨
// 운영자(isAdmin)는 목록에서 바로 삭제할 수 있음 (확인 창을 한 번 거침)
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { generatePath, Link, useSearchParams } from 'react-router';
import { useLoad } from '../../shared/hooks/useLoad';
import { EmptyView } from '../../shared/ui/EmptyView';
import { ErrorView } from '../../shared/ui/ErrorView';
import { LoadingView } from '../../shared/ui/LoadingView';
import { boardApi } from './boardApi';
import {
  blockStart,
  boardErrorMessage,
  formatDate,
  PAGE_BUTTON_COUNT,
  pageNumbers,
  parsePage,
} from './boardFormat';
import { ConfirmButton } from './ConfirmButton';

const MAX_KEYWORD_LENGTH = 100;

interface PostListViewProps {
  detailPath: string; // 예) paths.C18_DETAIL ( :postId 포함 )
  isAdmin?: boolean;
  notice?: string; // 다른 화면(작성·수정·상세 삭제)에서 넘어온 결과 안내
}

// 1페이지·검색어 없음은 주소에 적지 않음
function listParams(page: number, keyword: string): URLSearchParams {
  const params = new URLSearchParams();
  if (keyword) params.set('q', keyword);
  if (page > 1) params.set('page', String(page));
  return params;
}

export function PostListView({
                               detailPath,
                               isAdmin = false,
                               notice,
                             }: PostListViewProps) {
  const [searchParams, setSearchParams] = useSearchParams();
  const page = parsePage(searchParams.get('page'));
  const keyword = (searchParams.get('q') ?? '').trim();

  const load = useCallback(() => boardApi.listPosts(page, keyword), [page, keyword]);
  const { state, reload, refresh } = useLoad(
    load,
    '공지 목록을 불러오지 못했습니다.',
  );
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [deleteMessage, setDeleteMessage] = useState<string | null>(null);

  const goTo = (nextPage: number, nextKeyword: string = keyword) => {
    setSearchParams(listParams(nextPage, nextKeyword));
  };

  // 주소에 적힌 페이지가 마지막 페이지보다 크면(글이 지워졌거나 주소를 고친 경우) 마지막 페이지로
  const data = state.status === 'ready' ? state.data : null;
  useEffect(() => {
    if (data && data.items.length === 0 && data.totalPages > 0 && page > data.totalPages) {
      setSearchParams(listParams(data.totalPages, keyword), { replace: true });
    }
  }, [data, page, keyword, setSearchParams]);

  const search = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const typed = new FormData(event.currentTarget).get('q');
    goTo(1, String(typed ?? '').trim());
  };

  const remove = async (postId: string, isOnlyItem: boolean) => {
    setDeletingId(postId);
    setDeleteMessage(null);
    try {
      await boardApi.deletePost(postId);
      setDeleteMessage('공지를 삭제했습니다.');
      // 이 페이지의 마지막 글을 지웠고 이전 페이지가 있으면 이전 페이지로 (주소가 바뀌어 목록을 새로 불러옴)
      if (isOnlyItem && page > 1) {
        goTo(page - 1);
      } else {
        refresh();
      }
    } catch (error) {
      // 이미 지워진 글(404)은 목록만 새로 불러옴
      setDeleteMessage(boardErrorMessage(error, '공지를 삭제하지 못했습니다.'));
      reload();
    } finally {
      setDeletingId(null);
    }
  };

  // 결과 안내는 한 번에 하나만. 방금 한 삭제 결과가 넘어온 안내를 대체함
  // 마지막 한 건을 지워 목록이 비어도 사라지지 않게 빈 화면에도 같이 보여 줌
  const message = deleteMessage ?? notice;
  const noticeView = message && (
    <p className="board-notice" role="status">
      {message}
    </p>
  );

  // 검색창은 로딩·오류 중에도 보여 줌. 검색어가 바뀌면(검색·초기화·뒤로 가기) key로 입력칸을 새로 채움
  const searchForm = (
    <form key={keyword} className="board-search" role="search" onSubmit={search}>
      <input
        className="board-search__input"
        type="search"
        name="q"
        defaultValue={keyword}
        maxLength={MAX_KEYWORD_LENGTH}
        placeholder="공지 제목 검색"
        aria-label="공지 제목 검색"
      />
      <button type="submit" className="button">
        검색
      </button>
      {keyword && (
        <button type="button" className="button" onClick={() => goTo(1, '')}>
          초기화
        </button>
      )}
    </form>
  );

  const renderBody = () => {
    if (state.status === 'loading') return <LoadingView />;
    if (state.status === 'error') {
      return <ErrorView message={state.message} onRetry={reload} />;
    }

    const { items, totalElements, totalPages } = state.data;
    if (items.length === 0) {
      // 마지막 페이지로 옮겨 가는 중이면 잠깐 비워 둠
      if (page > 1 && totalPages > 0) return null;
      return (
        <EmptyView
          message={
            keyword
              ? `‘${keyword}’에 해당하는 공지가 없습니다.`
              : '등록된 공지가 없습니다.'
          }
        />
      );
    }

    return (
      <>
        {keyword && (
          <p className="board-muted board-search__summary">
            ‘{keyword}’ 검색 결과 {totalElements}건
          </p>
        )}
        <ul className="board-list">
          {items.map((post) => (
            <li key={post.id} className="board-list__row">
              <Link
                className="board-list__item"
                to={generatePath(detailPath, { postId: post.id })}
              >
                <span className="board-list__title">{post.title}</span>
                <span className="board-list__meta">
                  {formatDate(post.createdAt)} · 댓글 {post.commentCount}
                </span>
              </Link>
              {isAdmin && (
                <ConfirmButton
                  label="삭제"
                  ariaLabel={`공지 삭제 (${post.title})`}
                  warning="이 공지를 삭제할까요? 되돌릴 수 없습니다."
                  confirmLabel="삭제"
                  pending={deletingId === post.id}
                  onConfirm={() => void remove(post.id, items.length === 1)}
                />
              )}
            </li>
          ))}
        </ul>
        {totalPages > 1 && (
          <nav className="board-pager" aria-label="공지 페이지 이동">
            <button
              type="button"
              className="button"
              disabled={blockStart(page) <= 1}
              onClick={() => goTo(blockStart(page) - PAGE_BUTTON_COUNT)}
            >
              이전
            </button>
            <ol className="board-pager__list">
              {pageNumbers(page, totalPages).map((number) => (
                <li key={number}>
                  <button
                    type="button"
                    className={
                      number === page
                        ? 'board-pager__page board-pager__page--current'
                        : 'board-pager__page'
                    }
                    aria-label={`${number}페이지`}
                    aria-current={number === page ? 'page' : undefined}
                    onClick={() => goTo(number)}
                  >
                    {number}
                  </button>
                </li>
              ))}
            </ol>
            <button
              type="button"
              className="button"
              disabled={blockStart(page) + PAGE_BUTTON_COUNT > totalPages}
              onClick={() => goTo(blockStart(page) + PAGE_BUTTON_COUNT)}
            >
              다음
            </button>
          </nav>
        )}
      </>
    );
  };

  return (
    <>
      {noticeView}
      {searchForm}
      {renderBody()}
    </>
  );
}
