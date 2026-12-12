package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.SubmissionFileView;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"local", "test"})
public class LocalSubmissionDownloadLinks {

    private static final String ALGORITHM = "HmacSHA256";

    private final Clock clock;
    private final SecretKeySpec signingKey;

    public LocalSubmissionDownloadLinks(Clock clock) {
        this.clock = clock;

        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        this.signingKey = new SecretKeySpec(key, ALGORITHM);
    }

    public SubmissionFileView issue(Long actorId, Long submissionId, Duration lifetime) {
        long expires = clock.instant().plus(lifetime).getEpochSecond();
        String signature = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(sign(actorId, submissionId, expires));

        URI url = URI.create(
            "/api/v1/submissions/" + submissionId + "/file/content"
                + "?expires=" + expires + "&sig=" + signature
        );

        return new SubmissionFileView(url, Instant.ofEpochSecond(expires));
    }

    public void requireValid(
        Long actorId,
        Long submissionId,
        long expires,
        String signature
    ) {
        if (expires <= clock.instant().getEpochSecond() || signature.length() != 43) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        byte[] provided;
        try {
            provided = Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }

        if (!MessageDigest.isEqual(sign(actorId, submissionId, expires), provided)) {
            throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
        }
    }

    private byte[] sign(Long actorId, Long submissionId, long expires) {
        String payload = actorId + ":" + submissionId + ":" + expires;

        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(signingKey);
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("PDF 열람 링크 서명에 실패했습니다.", exception);
        }
    }
}
