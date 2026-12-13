package com.ragdesk.platform.knowledge.pdf;

import com.ragdesk.platform.global.external.storage.FileStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.INVALID_PDF;
import static com.ragdesk.platform.knowledge.pdf.PdfExtractionException.Reason.STORAGE_READ_FAILED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PdfBoxTextExtractorTest {

    private static final String OBJECT_KEY = "submissions/test-document.pdf";

    private final FileStorage fileStorage = mock(FileStorage.class);
    private final PdfBoxTextExtractor extractor =
        new PdfBoxTextExtractor(fileStorage, 1, Duration.ofSeconds(5));

    @AfterEach
    void shutDownExtractor() {
        extractor.shutdown();
    }

    @Test
    void preservesPageNumbersAndKeepsImageAndBlankPagesAsFailures() throws IOException {
        AtomicBoolean streamClosed = new AtomicBoolean();
        byte[] pdf = mixedPdf();
        when(fileStorage.load(OBJECT_KEY)).thenReturn(new ByteArrayInputStream(pdf) {
            @Override
            public void close() throws IOException {
                streamClosed.set(true);
                super.close();
            }
        });

        List<PageText> pages = extractor.extract(OBJECT_KEY);

        assertThat(pages).extracting(PageText::pageNo).containsExactly(1, 2, 3, 4);
        assertThat(pages.get(0)).isEqualTo(new PageText(1, "Delivery terms", false));
        assertThat(pages.get(1)).isEqualTo(new PageText(2, "", true));
        assertThat(pages.get(2).failed()).isFalse();
        assertThat(pages.get(2).text()).contains("Item", "Price");
        assertThat(pages.get(3)).isEqualTo(new PageText(4, "", true));
        assertThat(streamClosed.get()).isTrue();
    }

    @Test
    void rejectsCorruptPdf() {
        byte[] corruptPdf = "%PDF-1.7\nmissing PDF objects"
            .getBytes(StandardCharsets.US_ASCII);
        returnSource(corruptPdf);

        assertFailure(INVALID_PDF);
    }

    @Test
    void rejectsEncryptedPdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.protect(new StandardProtectionPolicy(
                "owner-password", "reader-password", new AccessPermission()
            ));
            returnSource(save(document));
        }

        assertFailure(INVALID_PDF);
    }

    @Test
    void rejectsPdfOverPageLimit() throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (int pageNo = 1; pageNo <= 101; pageNo++) {
                document.addPage(new PDPage());
            }
            returnSource(save(document));
        }

        assertFailure(INVALID_PDF);
    }

    @Test
    void rejectsSourceOverByteLimit() {
        returnSource(new byte[20 * 1024 * 1024 + 1]);

        assertFailure(INVALID_PDF);
    }

    @Test
    void reportsStorageOpenFailure() {
        when(fileStorage.load(OBJECT_KEY))
            .thenThrow(new IllegalStateException("Missing object"));

        assertFailure(STORAGE_READ_FAILED);
    }

    @Test
    void reportsStorageReadFailureAndClosesStream() {
        AtomicBoolean streamClosed = new AtomicBoolean();
        when(fileStorage.load(OBJECT_KEY)).thenReturn(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Storage read failed");
            }

            @Override
            public void close() {
                streamClosed.set(true);
            }
        });

        assertFailure(STORAGE_READ_FAILED);
        assertThat(streamClosed.get()).isTrue();
    }

    private void returnSource(byte[] source) {
        when(fileStorage.load(OBJECT_KEY)).thenReturn(new ByteArrayInputStream(source));
    }

    private void assertFailure(PdfExtractionException.Reason expectedReason) {
        PdfExtractionException exception = assertThrows(
            PdfExtractionException.class,
            () -> extractor.extract(OBJECT_KEY)
        );
        assertThat(exception.reason()).isEqualTo(expectedReason);
    }

    private static byte[] mixedPdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage textPage = new PDPage();
            document.addPage(textPage);
            try (PDPageContentStream content = new PDPageContentStream(document, textPage)) {
                writeText(content, 50, 700, "Delivery terms");
            }

            PDPage imagePage = new PDPage();
            document.addPage(imagePage);
            try (PDPageContentStream content = new PDPageContentStream(document, imagePage)) {
                BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
                content.drawImage(
                    LosslessFactory.createFromImage(document, image), 50, 650, 80, 80
                );
            }

            PDPage tablePage = new PDPage();
            document.addPage(tablePage);
            try (PDPageContentStream content = new PDPageContentStream(document, tablePage)) {
                content.addRect(50, 675, 200, 30);
                content.moveTo(150, 675);
                content.lineTo(150, 705);
                content.stroke();
                writeText(content, 60, 685, "Item");
                writeText(content, 160, 685, "Price");
            }

            document.addPage(new PDPage());
            return save(document);
        }
    }

    private static void writeText(
        PDPageContentStream content,
        float x,
        float y,
        String text
    ) throws IOException {
        content.beginText();
        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        document.save(output);
        return output.toByteArray();
    }
}
