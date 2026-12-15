package com.ragdesk.platform.token.dto;

import com.ragdesk.platform.token.service.TokenProduct;

import java.util.List;

// API-04-02 응답 {"products":[{code,quantity,amount,currency}]}
public record TokenProductsView(List<TokenProduct> products) {}
