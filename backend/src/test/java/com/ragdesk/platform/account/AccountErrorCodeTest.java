package com.ragdesk.platform.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.global.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class AccountErrorCodeTest {

    @Test
    void profileRequiredIs403WithSpecCode() {
        AccountErrorCode code = AccountErrorCode.PROFILE_REQUIRED;

        // 프론트가 분기하는 값이라 이름이 바뀌면 안 됨 (api.md 15장)
        assertThat(code.name()).isEqualTo("PROFILE_REQUIRED");
        assertThat(code.status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(code.message()).isNotBlank();
    }

    @Test
    void businessExceptionCarriesTheCode() {
        BusinessException e = new BusinessException(AccountErrorCode.PROFILE_REQUIRED);

        assertThat(e.errorCode()).isSameAs(AccountErrorCode.PROFILE_REQUIRED);
    }

}
