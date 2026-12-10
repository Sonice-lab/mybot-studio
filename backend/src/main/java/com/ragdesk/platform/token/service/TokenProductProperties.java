package com.ragdesk.platform.token.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

// application.yml의 app.token.products를 읽어 오는 설정 (#28)
// 가격은 서버 설정에서 읽음 (상세설계 부록 PAY-D08). 값이 잘못되면 서버가 시작되지 않음
// 통화는 KRW 고정이라 설정에 두지 않음 → TokenProductCatalog.CURRENCY
@Validated
@ConfigurationProperties(prefix = "app.token")
public record TokenProductProperties(@NotEmpty List<@Valid Product> products) {

    public record Product(@NotBlank String code, @Positive int quantity, @Positive long amount) {}
}
