package com.ragdesk.platform.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import com.ragdesk.platform.application.error.ApplicationErrorCode;
import com.ragdesk.platform.global.error.BusinessException;
import com.ragdesk.platform.global.error.CommonErrorCode;
import com.ragdesk.platform.global.error.ErrorCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class SubmissionPdfValidatorTest {

    private final SubmissionPdfValidator validator =
        new SubmissionPdfValidator(1, Duration.ofSeconds(5));

    @AfterEach
    void shutDownValidator() {
        validator.shutdown();
    }

    @Test
    void 텍스트가_있는_PDF는_페이지_수를_반환한다() throws IOException {
        assertThat(validator.validate(pdfFile(pdfBytes(2, true, false))))
            .isEqualTo(2);
    }

    @Test
    void PDF로_위장한_파일을_거절한다() {
        MockMultipartFile file = pdfFile("plain text".getBytes(StandardCharsets.US_ASCII));

        assertRejected(validator, file, ApplicationErrorCode.INVALID_PDF);
    }

    @Test
    void PDF_헤더만_있는_손상된_파일을_거절한다() {
        MockMultipartFile file = pdfFile("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII));

        assertRejected(validator, file, ApplicationErrorCode.INVALID_PDF);
    }

    @Test
    void 텍스트를_추출할_수_없는_PDF를_거절한다() throws IOException {
        assertRejected(
            validator,
            pdfFile(pdfBytes(1, false, false)),
            ApplicationErrorCode.INVALID_PDF
        );
    }

    @Test
    void 암호화된_PDF를_거절한다() throws IOException {
        assertRejected(
            validator,
            pdfFile(pdfBytes(1, true, true)),
            ApplicationErrorCode.INVALID_PDF
        );
    }

    @Test
    void 백_한_쪽_PDF를_거절한다() throws IOException {
        assertRejected(
            validator,
            pdfFile(pdfBytes(101, true, false)),
            ApplicationErrorCode.INVALID_PDF
        );
    }

    @Test
    void 이십_MiB를_초과한_파일을_거절한다() {
        MockMultipartFile oversized = new MockMultipartFile(
            "file", "guide.pdf", "application/pdf", new byte[0]
        ) {
            @Override
            public boolean isEmpty() {
                return false;
            }

            @Override
            public long getSize() {
                return 20L * 1024 * 1024 + 1;
            }
        };

        assertRejected(validator, oversized, CommonErrorCode.PAYLOAD_TOO_LARGE);
    }

    @Test
    void 파싱_시간_초과_후에도_실행_중인_작업은_슬롯과_임시_파일을_유지한다()
        throws Exception {

        SubmissionPdfValidator limitedValidator =
            spy(new SubmissionPdfValidator(1, Duration.ofSeconds(1)));
        CountDownLatch releaseParser = new CountDownLatch(1);
        AtomicReference<Path> parseFile = new AtomicReference<>();
        MockMultipartFile file = pdfFile(pdfBytes(1, true, false));

        doAnswer(invocation -> {
            parseFile.set(invocation.getArgument(0, Path.class));
            if (!releaseParser.await(10, TimeUnit.SECONDS)) {
                throw new IOException("테스트에서 파서를 해제하지 않았습니다.");
            }
            return 1;
        }).when(limitedValidator).readPageCount(any(Path.class));

        try {
            assertRejected(limitedValidator, file, ApplicationErrorCode.INVALID_PDF);

            Path activeFile = parseFile.get();
            assertThat(activeFile).as("작업 스레드가 받은 임시 파일").isNotNull();
            assertThat(Files.exists(activeFile))
                .as("파서가 실행 중이면 임시 파일이 남아 있어야 함")
                .isTrue();

            assertRejected(
                limitedValidator,
                file,
                CommonErrorCode.SERVICE_UNAVAILABLE
            );

            releaseParser.countDown();

            assertTimeout(Duration.ofSeconds(3), () -> {
                long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
                while (Files.exists(activeFile) && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }

                assertThat(Files.exists(activeFile))
                    .as("백그라운드 파싱 종료 후 임시 파일 정리")
                    .isFalse();
            });
        } finally {
            releaseParser.countDown();
            limitedValidator.shutdown();
        }
    }

    private void assertRejected(
        SubmissionPdfValidator pdfValidator,
        MockMultipartFile file,
        ErrorCode expectedCode
    ) {
        assertThatThrownBy(() -> pdfValidator.validate(file))
            .isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.errorCode()).isEqualTo(expectedCode)
            );
    }

    private MockMultipartFile pdfFile(byte[] content) {
        return new MockMultipartFile("file", "guide.pdf", "application/pdf", content);
    }

    private byte[] pdfBytes(int pageCount, boolean withText, boolean encrypted)
        throws IOException {

        try (
            PDDocument document = new PDDocument();
            ByteArrayOutputStream output = new ByteArrayOutputStream()
        ) {
            PDPage firstPage = new PDPage();
            document.addPage(firstPage);

            for (int index = 1; index < pageCount; index++) {
                document.addPage(new PDPage());
            }

            if (withText) {
                try (PDPageContentStream content = new PDPageContentStream(document, firstPage)) {
                    content.beginText();
                    content.setFont(
                        new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12
                    );
                    content.newLineAtOffset(50, 700);
                    content.showText("Submission guide");
                    content.endText();
                }
            }

            if (encrypted) {
                document.protect(new StandardProtectionPolicy(
                    "owner-password", "reader-password", new AccessPermission()
                ));
            }

            document.save(output);
            return output.toByteArray();
        }
    }
}
