package com.ragdesk.platform.account.repository;

import java.util.Optional;

import com.ragdesk.platform.account.entity.Workspace;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// account 모듈 전용. 다른 모듈은 AccountService 계약(requireWorkspace, lockWorkspace)을 사용
public interface WorkspaceRepository extends JpaRepository<Workspace, Long> {

    Optional<Workspace> findByMemberId(Long memberId);

    // SELECT ... FOR UPDATE: 같은 워크스페이스를 잠그려는 다른 트랜잭션은 이 트랜잭션이 끝날 때까지 대기
    // 반드시 @Transactional 안에서 호출 (트랜잭션이 없으면 잠금이 바로 풀려 의미 없음)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Workspace w where w.id = :id")
    Optional<Workspace> findByIdForUpdate(@Param("id") Long id);

}
