// 공지 게시판 화면에서 쓰는 서버 응답 모양 (API 명세 부록 C.1, 백엔드 board/dto)
// ID는 문자열 (BIGINT 정밀도 보호), 시각은 ISO-8601 UTC

export interface BoardPostSummary {
  id: string;
  category: string; // P0는 공지(NOTICE)만
  title: string;
  commentCount: number; // 보이는 댓글 수 (삭제된 댓글 제외)
  createdAt: string;
}

export interface BoardPostDetail extends BoardPostSummary {
  content: string; // 일반 텍스트 (HTML을 해석하지 않고 글자로만 표시)
  commentsEnabled: boolean;
  updatedAt: string;
}

export interface BoardComment {
  id: string;
  postId: string;
  authorName: string | null; // 등록된 이름이 없으면 null
  authorRole: string; // CLIENT · ADMIN
  mine: boolean; // 내가 쓴 댓글인지 (삭제 버튼 표시용, 권한은 서버가 따로 검증)
  content: string;
  createdAt: string;
}

// 목록 응답 공통 형식 (API 2장)
export interface BoardPage<T> {
  items: T[];
  nextCursor: string | null;
}

// 작성·수정 입력 (제목 100자·본문 5,000자 이하)
export interface BoardPostInput {
  title: string;
  content: string;
  commentsEnabled: boolean;
}

export const TITLE_MAX = 100;
export const CONTENT_MAX = 5000;
export const COMMENT_MAX = 500;
