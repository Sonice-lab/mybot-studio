package com.ragdesk.platform.board.repository;

import com.ragdesk.platform.board.entity.BoardPost;
import com.ragdesk.platform.board.entity.BoardPostCategory;
import com.ragdesk.platform.board.entity.BoardPostStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BoardPostRepository extends JpaRepository<BoardPost, Long> {

    // API-10-01 목록(번호 페이지). 게시 상태만, 최신순. 인덱스 ix_board_posts_category_status_id (category, status, id) 사용
    @Query(value = """
            select p from BoardPost p
            where p.category = :category and p.status = :status
            order by p.id desc
            """,
        countQuery = """
            select count(p) from BoardPost p
            where p.category = :category and p.status = :status
            """)
    Page<BoardPost> findPage(@Param("category") BoardPostCategory category,
                             @Param("status") BoardPostStatus status, Pageable pageable);

    // 제목 검색. pattern은 서비스가 만든 LIKE 패턴(앞뒤 %, 특수문자는 '!'로 이스케이프)이며 대소문자를 구분하지 않는다
    @Query(value = """
            select p from BoardPost p
            where p.category = :category and p.status = :status
              and lower(p.title) like lower(:pattern) escape '!'
            order by p.id desc
            """,
        countQuery = """
            select count(p) from BoardPost p
            where p.category = :category and p.status = :status
              and lower(p.title) like lower(:pattern) escape '!'
            """)
    Page<BoardPost> findPageByTitle(@Param("category") BoardPostCategory category,
                                    @Param("status") BoardPostStatus status,
                                    @Param("pattern") String pattern, Pageable pageable);

    // 상세·수정·삭제: 삭제되었거나 없는 글은 비어 있음 → 서비스에서 404로 바꾼다
    Optional<BoardPost> findByIdAndStatus(Long id, BoardPostStatus status);

    // 수정·삭제 전용: 글 행을 잠그고 읽는다 (SELECT ... FOR UPDATE). 운영자 두 명이 같은 글을 동시에 고칠 때,
    // 한쪽이 읽어 둔 옛 상태(PUBLISHED)로 다른 쪽의 삭제를 덮어쓰지 않도록 뒤 요청은 앞 요청이 끝날 때까지 기다린다
    // 상태는 조건에 넣지 않는다: 기다린 뒤 읽은 최신 상태를 서비스가 확인해 삭제된 글이면 404로 바꾼다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from BoardPost p where p.id = :id")
    Optional<BoardPost> findByIdForUpdate(@Param("id") Long id);
}
