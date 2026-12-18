package com.ragdesk.platform.payment.service;

import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.payment.repository.PaymentQueryRow;
import com.ragdesk.platform.payment.repository.PaymentRepository;
import com.ragdesk.platform.payment.service.PaymentQueryAccess.CustomerScope;
import com.ragdesk.platform.payment.service.PaymentQueryAccess.Scope;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PaymentQueryService {

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;

    private final PaymentRepository paymentRepository;
    private final PaymentQueryAccess access;

    public PaymentQueryService(PaymentRepository paymentRepository, PaymentQueryAccess access) {
        this.paymentRepository = paymentRepository;
        this.access = access;
    }

    public CursorPage<PaymentQueryRow> listPayments(
        LoginUser actor, String cursor, Integer requestedLimit
    ) {
        Scope scope = access.requireScope(actor);
        int pageSize = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (pageSize < 1 || pageSize > MAX_LIMIT) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        PaymentCursor position = PaymentCursor.decode(cursor);
        boolean firstPage = position == null;
        // 첫 페이지에서는 쿼리의 firstPage 조건이 경계값 비교를 건너뛴다.
        Instant cursorCreatedAt = firstPage ? Instant.EPOCH : position.createdAt();
        long cursorId = firstPage ? 0L : position.id();
        Limit fetchLimit = Limit.of(pageSize + 1);

        List<PaymentQueryRow> rows;
        if (scope instanceof CustomerScope customer) {
            List<Long> botIds = access.findOwnedBotIds(customer);
            if (botIds.isEmpty()) {
                return CursorPage.of(List.of());
            }
            rows = paymentRepository.findCustomerPaymentPage(
                botIds, firstPage, cursorCreatedAt, cursorId, fetchLimit);
        } else {
            rows = paymentRepository.findOperatorPaymentPage(
                firstPage, cursorCreatedAt, cursorId, fetchLimit);
        }

        if (rows.size() <= pageSize) {
            return CursorPage.of(rows);
        }

        List<PaymentQueryRow> items = List.copyOf(rows.subList(0, pageSize));
        PaymentQueryRow last = items.getLast();
        return new CursorPage<>(items, new PaymentCursor(last.createdAt(), last.id()).encode());
    }

    public PaymentQueryRow getPayment(LoginUser actor, Long paymentId) {
        Scope scope = access.requireScope(actor);
        PaymentQueryRow payment = paymentRepository.findPaymentQueryRowById(paymentId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        access.requireDetailAccess(scope, payment.botId());
        return payment;
    }
}
