// 공지 게시판 API 호출 모음 (#227, 백엔드 #226, API-10-01~08)
import { apiClient } from '../../shared/api/apiClient';
import type {
  BoardComment,
  BoardPage,
  BoardPostDetail,
  BoardPostInput,
  BoardPostSummary,
} from './types';

function postPath(postId: string): string {
  return `/board/posts/${encodeURIComponent(postId)}`;
}

function withCursor(path: string, cursor?: string | null): string {
  return cursor ? `${path}?cursor=${encodeURIComponent(cursor)}` : path;
}

export const boardApi = {
  // API-10-01. 공지 목록, 최신순 30건 (cursor 없으면 첫 페이지)
  listPosts: (cursor?: string | null) =>
    apiClient.get<BoardPage<BoardPostSummary>>(
      withCursor('/board/posts', cursor),
    ),

  // API-10-02. 삭제된 글은 404
  getPost: (postId: string) => apiClient.get<BoardPostDetail>(postPath(postId)),

  // API-10-03. 운영자만
  createPost: (input: BoardPostInput) =>
    apiClient.post<BoardPostDetail>('/admin/board/posts', input),

  // API-10-04. 운영자만. commentsEnabled는 항상 보냄
  updatePost: (postId: string, input: BoardPostInput) =>
    apiClient.put<BoardPostDetail>(
      `/admin/board/posts/${encodeURIComponent(postId)}`,
      input,
    ),

  // API-10-05. 운영자만, 응답 본문 없음(204)
  deletePost: (postId: string) =>
    apiClient.delete<void>(`/admin/board/posts/${encodeURIComponent(postId)}`),

  // API-10-06. 댓글은 오래된 순
  listComments: (postId: string, cursor?: string | null) =>
    apiClient.get<BoardPage<BoardComment>>(
      withCursor(`${postPath(postId)}/comments`, cursor),
    ),

  // API-10-07. 500자 이하. 댓글을 막은 글은 409 COMMENTS_DISABLED
  createComment: (postId: string, content: string) =>
    apiClient.post<BoardComment>(`${postPath(postId)}/comments`, { content }),

  // API-10-08. 본인 댓글 또는 운영자, 응답 본문 없음(204)
  deleteComment: (commentId: string) =>
    apiClient.delete<void>(`/board/comments/${encodeURIComponent(commentId)}`),
};
