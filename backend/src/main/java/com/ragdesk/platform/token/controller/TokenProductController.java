package com.ragdesk.platform.token.controller;

import com.ragdesk.platform.global.response.ApiResponse;
import com.ragdesk.platform.token.dto.TokenProductsView;
import com.ragdesk.platform.token.service.TokenProductCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 충전 상품 목록 (#28). 로그인만 필요 (가격은 공개 정보라 챗봇·워크스페이스 확인 없음)
@RestController
@RequestMapping("/api/v1")
public class TokenProductController {

    private final TokenProductCatalog catalog;

    public TokenProductController(TokenProductCatalog catalog) {
        this.catalog = catalog;
    }

    // API-04-02
    @GetMapping("/token-products")
    public ApiResponse<TokenProductsView> list() {
        return ApiResponse.of(new TokenProductsView(catalog.all()));
    }
}
