package com.ragdesk.platform.application.service;

import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import jakarta.annotation.PreDestroy;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class SubmissionPdfValidator {

    private static final Logger log =
        LoggerFactory.getLogger(SubmissionPdfValidator.class);

    private static final long MAX_FILE_SIZE = 20L * 1024 * 1024;
    private static final int MAX_PAGE_COUNT = 100;
    private static final long MAX_PDF_CACHE_SIZE = 64L * 1024 * 1024;
    private static final byte[] PDF_HEADER =
        "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final Semaphore validationSlots;
    private final ExecutorService executor;
    private final Duration parseTimeout;

    public SubmissionPdfValidator() {
        this(2, Duration.ofSeconds(5));
    }

    SubmissionPdfValidator(int maxConcurrentValidations, Duration parseTimeout) {
        this.validationSlots = new Semaphore(maxConcurrentValidations);
        this.executor = Executors.newFixedThreadPool(
            maxConcurrentValidations,
            Thread.ofPlatform().daemon().name("submission-pdf-", 0).factory()
        );
        this.parseTimeout = parseTimeout;
    }

    public int validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw invalidPdf();
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(CommonErrorCode.PAYLOAD_TOO_LARGE);
        }
        if (!validationSlots.tryAcquire()) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }

        Path temporaryFile = null;
        boolean handedOff = false;

        try {
            temporaryFile = Files.createTempFile("submission-pdf-", ".pdf");
            copyPdf(file, temporaryFile);

            Path parseFile = temporaryFile;
            Future<Integer> result = executor.submit(() -> {
                try {
                    return readPageCount(parseFile);
                } finally {
                    // 요청이 시간 초과돼도 파싱이 끝난 뒤 파일과 슬롯을 해제한다.
                    deleteTemporaryFile(parseFile);
                    validationSlots.release();
                }
            });

            handedOff = true;
            return awaitPageCount(result);
        } catch (IOException exception) {
            throw invalidPdf();
        } catch (RejectedExecutionException exception) {
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        } finally {
            if (!handedOff) {
                deleteTemporaryFile(temporaryFile);
                validationSlots.release();
            }
        }
    }

    private void copyPdf(MultipartFile file, Path target) throws IOException {
        try (InputStream input = new BufferedInputStream(file.getInputStream())) {
            input.mark(PDF_HEADER.length);
            if (!Arrays.equals(input.readNBytes(PDF_HEADER.length), PDF_HEADER)) {
                throw invalidPdf();
            }

            input.reset();
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    int readPageCount(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(
            file.toFile(),
            MemoryUsageSetting.setupTempFileOnly(MAX_PDF_CACHE_SIZE).streamCache
        )) {
            if (document.isEncrypted()) {
                throw invalidPdf();
            }

            int pageCount = document.getNumberOfPages();
            if (pageCount < 1 || pageCount > MAX_PAGE_COUNT) {
                throw invalidPdf();
            }

            TextPresenceWriter output = new TextPresenceWriter();
            new PDFTextStripper().writeText(document, output);
            if (!output.hasText()) {
                throw invalidPdf();
            }

            return pageCount;
        }
    }

    private int awaitPageCount(Future<Integer> result) {
        try {
            return result.get(parseTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            log.warn("제출 PDF 파싱 응답 대기 시간이 초과되었습니다.");
            throw invalidPdf();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof BusinessException businessException) {
                throw businessException;
            }
            if (cause instanceof IOException) {
                throw invalidPdf();
            }
            throw new IllegalStateException(
                "제출 PDF 검증 중 예기치 않은 오류가 발생했습니다.", cause
            );
        }
    }

    private void deleteTemporaryFile(Path file) {
        if (file == null) {
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException exception) {
            log.warn("제출 PDF 검증용 임시 파일 삭제에 실패했습니다.", exception);
        }
    }

    private BusinessException invalidPdf() {
        return new BusinessException(ApplicationErrorCode.INVALID_PDF);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    private static final class TextPresenceWriter extends Writer {

        private boolean hasText;

        @Override
        public void write(char[] buffer, int offset, int length) {
            if (hasText) {
                return;
            }

            for (int index = offset; index < offset + length; index++) {
                if (!Character.isWhitespace(buffer[index])
                    && !Character.isSpaceChar(buffer[index])) {
                    hasText = true;
                    return;
                }
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        boolean hasText() {
            return hasText;
        }
    }
}
