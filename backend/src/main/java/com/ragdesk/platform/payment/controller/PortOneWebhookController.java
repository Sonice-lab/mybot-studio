package com.ragdesk.platform.payment.controller;

import com.ragdesk.platform.payment.service.WebhookService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PortOneWebhookController {

    private static final List<String> SIGNATURE_HEADERS = List.of(
        "webhook-id", "webhook-timestamp", "webhook-signature"
    );

    private final WebhookService webhookService;

    @PostMapping("/api/v1/webhooks/portone")
    public ResponseEntity<Void> receive(
        @RequestBody String rawBody,
        @RequestHeader HttpHeaders headers
    ) {
        Map<String, String> signatureHeaders = new HashMap<>();
        for (String name : SIGNATURE_HEADERS) {
            String value = headers.getFirst(name);
            if (value != null) {
                signatureHeaders.put(name, value);
            }
        }

        webhookService.receive(rawBody, signatureHeaders);
        return ResponseEntity.noContent().build();
    }
}
