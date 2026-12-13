package com.ragdesk.platform.knowledge.pdf;

import com.ragdesk.platform.global.external.storage.FileStorage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.TIMEOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PdfBoxTextExtractorTimeoutTest {

    private static final String BLOCKED_KEY = "submissions/blocked.pdf";
    private static final String NORMAL_KEY = "submissions/normal.pdf";

    @Test
    void releasesExtractionSlotAfterTimeout() throws IOException {
        CountDownLatch firstReadStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstRead = new CountDownLatch(1);
        CountDownLatch firstStreamClosed = new CountDownLatch(1);
        byte[] normalPdf = textPdf();

        FileStorage fileStorage = mock(FileStorage.class);
        when(fileStorage.load(BLOCKED_KEY)).thenReturn(new InputStream() {
            @Override
            public int read() throws IOException {
                firstReadStarted.countDown();
                try {
                    releaseFirstRead.await();
                    return -1;
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    InterruptedIOException readInterrupted =
                        new InterruptedIOException("테스트용 PDF 읽기가 중단됐습니다.");
                    readInterrupted.initCause(exception);
                    throw readInterrupted;
                }
            }

            @Override
            public void close() {
                firstStreamClosed.countDown();
            }
        });
        when(fileStorage.load(NORMAL_KEY))
            .thenAnswer(invocation -> new ByteArrayInputStream(normalPdf));

        PdfBoxTextExtractor extractor =
            new PdfBoxTextExtractor(fileStorage, 1, Duration.ofSeconds(2));

        try {
            PdfExtractionException firstFailure = assertThrows(
                PdfExtractionException.class,
                () -> extractor.extract(BLOCKED_KEY)
            );

            assertThat(firstReadStarted.getCount())
                .as("첫 번째 작업이 실제로 저장소 읽기에 진입했다")
                .isZero();
            assertThat(firstFailure.reason()).isEqualTo(TIMEOUT);

            List<PageText> pages;
            try {
                pages = extractor.extract(NORMAL_KEY);
            } catch (PdfExtractionException exception) {
                throw new AssertionError(
                    "첫 요청의 TIMEOUT 이후 정상 PDF를 추출할 수 있어야 합니다. "
                        + "두 번째 요청의 실패 사유: " + exception.reason(),
                    exception
                );
            }

            assertThat(pages).containsExactly(new PageText(1, "Normal PDF", false));
            assertThat(firstStreamClosed.getCount())
                .as("후속 작업을 완료하기 전에 첫 번째 원본 스트림이 닫혔다")
                .isZero();
        } finally {
            releaseFirstRead.countDown();
            extractor.shutdown();
        }
    }

    private static byte[] textPdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText("Normal PDF");
                content.endText();
            }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }
}
