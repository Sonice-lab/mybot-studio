package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.dto.SubmissionFileView;
import com.ragdesk.platform.application.dto.SubmissionView;
import com.ragdesk.platform.application.entity.Submission;
import com.ragdesk.platform.application.repository.ProductionJobRepository;
import com.ragdesk.platform.application.repository.SubmissionRepository;
import com.ragdesk.platform.global.auth.LoginUser;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.external.storage.FileStorage;
import com.ragdesk.platform.global.response.CursorPage;
import com.ragdesk.platform.knowledge.service.TestQuestionService;
import com.ragdesk.platform.support.service.SupportRoomService;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubmissionQueryService {

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;
    private static final Duration FILE_URL_LIFETIME = Duration.ofMinutes(5);

    private final ProductionJobRepository productionJobRepository;
    private final SubmissionRepository submissionRepository;
    private final SupportRoomService supportRoomService;
    private final TestQuestionService testQuestionService;
    private final FileStorage fileStorage;
    private final Optional<LocalSubmissionDownloadLinks> localDownloadLinks;
    private final Clock clock;

    public CursorPage<SubmissionView> list(
        LoginUser actor,
        Long jobId,
        String cursor,
        Integer requestedLimit
    ) {
        requireJobAccess(actor, jobId);

        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        PageRequest page = PageRequest.of(0, limit + 1);
        List<Submission> rows;

        if (cursor == null) {
            rows = submissionRepository.findByJobIdOrderByCreatedAtDescIdDesc(jobId, page);
        } else {
            CursorPosition position = decodeCursor(cursor, jobId);
            rows = submissionRepository.findPageBefore(
                jobId, position.createdAt(), position.submissionId(), page
            );
        }

        List<Submission> pageRows = rows.subList(0, Math.min(limit, rows.size()));
        List<SubmissionView> items = pageRows.stream()
            .map(this::toSubmissionView)
            .toList();

        String nextCursor = rows.size() > limit
            ? encodeCursor(jobId, pageRows.getLast())
            : null;

        return new CursorPage<>(items, nextCursor);
    }

    Optional<SubmissionView> findCurrentSubmission(Long jobId, Long submissionId) {
        if (submissionId == null) {
            return Optional.empty();
        }

        return submissionRepository.findById(submissionId)
            .filter(submission -> jobId.equals(submission.getJobId()))
            .map(this::toSubmissionView);
    }

    private SubmissionView toSubmissionView(Submission submission) {
        return SubmissionView.from(
            submission,
            testQuestionService.findSubmissionQuestions(submission.getId())
        );
    }

    public SubmissionFileView issueFileUrl(LoginUser actor, Long submissionId) {
        Submission submission = requireSubmissionAccess(actor, submissionId);

        if (localDownloadLinks.isPresent()) {
            return localDownloadLinks.get().issue(
                actor.id(), submission.getId(), FILE_URL_LIFETIME
            );
        }

        Instant expiresAt = clock.instant().plus(FILE_URL_LIFETIME);
        return new SubmissionFileView(
            fileStorage.temporaryUrl(submission.getObjectKey(), FILE_URL_LIFETIME),
            expiresAt
        );
    }

    public InputStream openLocalFile(
        LoginUser actor,
        Long submissionId,
        long expires,
        String signature
    ) {
        LocalSubmissionDownloadLinks links = localDownloadLinks
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        links.requireValid(actor.id(), submissionId, expires, signature);
        Submission submission = requireSubmissionAccess(actor, submissionId);

        try {
            return fileStorage.load(submission.getObjectKey());
        } catch (UncheckedIOException exception) {
            if (exception.getCause() instanceof NoSuchFileException) {
                throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
            }
            throw exception;
        }
    }

    private Submission requireSubmissionAccess(LoginUser actor, Long submissionId) {
        Submission submission = submissionRepository.findById(submissionId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        requireJobAccess(actor, submission.getJobId());
        return submission;
    }

    private void requireJobAccess(LoginUser actor, Long jobId) {
        Long roomId = productionJobRepository.findRoomIdByJobId(jobId)
            .orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

        supportRoomService.requireRoomAccess(roomId, actor);
    }

    private String encodeCursor(Long jobId, Submission last) {
        String payload = jobId + "|" + last.getCreatedAt() + "|" + last.getId();

        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private CursorPosition decodeCursor(String cursor, Long jobId) {
        if (cursor.isBlank() || cursor.length() > 256) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }

        try {
            String payload = new String(
                Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8
            );
            String[] parts = payload.split("\\|", -1);
            if (parts.length != 3 || !jobId.toString().equals(parts[0])) {
                throw new IllegalArgumentException("Invalid submission cursor scope");
            }

            Instant createdAt = Instant.parse(parts[1]);
            long submissionId = Long.parseLong(parts[2]);
            if (submissionId < 1) {
                throw new IllegalArgumentException("Invalid submission cursor ID");
            }

            return new CursorPosition(createdAt, submissionId);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
        }
    }

    private record CursorPosition(Instant createdAt, long submissionId) {}
}
