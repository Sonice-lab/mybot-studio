package com.ragdesk.platform.knowledge.pdf;

import com.ragdesk.platform.global.external.storage.FileStorage;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.INVALID_PDF;
import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.STORAGE_READ_FAILED;
import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.TIMEOUT;

/**
 * #35 제출 PDF의 페이지별 텍스트 추출 구현.
 * knowledge는 공동 작업 영역이며, #35의 구현 범위는 knowledge.pdf 패키지다.
 * #42 생성 워커가 이 추출기를 호출하고 실패 페이지 수를 저장한다.
 * #43 청커는 PageText 목록을 받아 청크를 생성한다.
 */
@Component
public class PdfBoxTextExtractor implements PdfTextExtractor {

    private static final int MAX_FILE_SIZE = 20 * 1024 * 1024;
    private static final int MAX_PAGE_COUNT = 100;
    private static final long MAX_PDF_CACHE_SIZE = 64L * 1024 * 1024;

    private final FileStorage fileStorage;
    private final ThreadPoolExecutor executor;
    private final Duration extractionTimeout;

    @Autowired
    public PdfBoxTextExtractor(FileStorage fileStorage) {
        this(fileStorage, 2, Duration.ofSeconds(5));
    }

    PdfBoxTextExtractor(
        FileStorage fileStorage,
        int workerCount,
        Duration extractionTimeout
    ) {
        this.fileStorage = fileStorage;
        this.extractionTimeout = extractionTimeout;
        this.executor = new ThreadPoolExecutor(
            workerCount,
            workerCount,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(workerCount),
            Thread.ofPlatform().daemon().name("knowledge-pdf-", 0).factory()
        );
    }

    @Override
    public List<PageText> extract(String objectKey) {
        Future<List<PageText>> result = executor.submit(
            () -> extractPages(readSource(objectKey))
        );

        try {
            return result.get(extractionTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            result.cancel(true);
            throw new PdfExtractionException(
                TIMEOUT, "PDF 추출 제한 시간을 초과했습니다.", exception
            );
        } catch (InterruptedException exception) {
            result.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("PDF 추출 대기가 중단되었습니다.", exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof PdfExtractionException extractionException) {
                throw extractionException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(
                "PDF 추출 중 예기치 않은 오류가 발생했습니다.", cause
            );
        }
    }

    private byte[] readSource(String objectKey) {
        byte[] source;
        try (InputStream input = fileStorage.load(objectKey)) {
            source = input.readNBytes(MAX_FILE_SIZE + 1);
        } catch (IOException | RuntimeException exception) {
            throw new PdfExtractionException(
                STORAGE_READ_FAILED, "PDF 원본을 읽지 못했습니다.", exception
            );
        }

        if (source.length == 0 || source.length > MAX_FILE_SIZE) {
            throw new PdfExtractionException(
                INVALID_PDF, "PDF 원본 크기가 허용 범위를 벗어났습니다."
            );
        }
        return source;
    }

    private List<PageText> extractPages(byte[] source) {
        try (PDDocument document = Loader.loadPDF(
            source,
            "",
            null,
            null,
            MemoryUsageSetting.setupTempFileOnly(MAX_PDF_CACHE_SIZE).streamCache
        )) {
            if (document.isEncrypted()) {
                throw new PdfExtractionException(
                    INVALID_PDF, "암호화된 PDF는 추출할 수 없습니다."
                );
            }

            int pageCount = document.getNumberOfPages();
            if (pageCount < 1 || pageCount > MAX_PAGE_COUNT) {
                throw new PdfExtractionException(
                    INVALID_PDF, "PDF 페이지 수가 허용 범위를 벗어났습니다."
                );
            }

            PDFTextStripper stripper = new PDFTextStripper();
            List<PageText> pages = new ArrayList<>(pageCount);
            for (int pageNo = 1; pageNo <= pageCount; pageNo++) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new PdfExtractionException(
                        TIMEOUT, "PDF 추출 작업이 취소되었습니다."
                    );
                }
                pages.add(extractPage(document, stripper, pageNo));
            }
            return List.copyOf(pages);
        } catch (IOException exception) {
            throw new PdfExtractionException(
                INVALID_PDF, "PDF 문서를 처리하지 못했습니다.", exception
            );
        }
    }

    private PageText extractPage(
        PDDocument document,
        PDFTextStripper stripper,
        int pageNo
    ) {
        stripper.setStartPage(pageNo);
        stripper.setEndPage(pageNo);

        try {
            String text = stripper.getText(document).strip();
            if (!text.isEmpty()) {
                return new PageText(pageNo, text, false);
            }
        } catch (IOException exception) {
            return new PageText(pageNo, "", true);
        }

        return new PageText(pageNo, "", true);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
