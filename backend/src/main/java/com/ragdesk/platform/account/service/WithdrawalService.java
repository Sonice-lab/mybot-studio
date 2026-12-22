package com.ragdesk.platform.account.service;

import com.ragdesk.platform.account.AccountErrorCode;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import org.springframework.stereotype.Service;

// 회원 탈퇴 (#70, API-02-09). 트랜잭션을 두지 않음:
// 막는 조건이 남으면 WithdrawalTx가 신청만 커밋한 뒤, 여기서 409를 던짐 (트랜잭션 안에서 던지면 신청도 롤백)
@Service
public class WithdrawalService {

    private final AccountService accountService;
    private final WithdrawalTx withdrawalTx;

    public WithdrawalService(AccountService accountService, WithdrawalTx withdrawalTx) {
        this.accountService = accountService;
        this.withdrawalTx = withdrawalTx;
    }

    // 고객만 (운영자 403), 이용 가능 상태(ACTIVE·WITHDRAWAL_REQUESTED)만
    public void withdraw(LoginUser loginUser) {
        Long workspaceId = accountService.requireWorkspace(loginUser);
        if (!withdrawalTx.withdraw(loginUser.id(), workspaceId)) {
            throw new BusinessException(AccountErrorCode.WITHDRAWAL_BLOCKED);
        }
    }
}
