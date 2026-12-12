package com.ragdesk.platform.global.external.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

// 진짜 AWS 없이 가짜 S3 클라이언트로 확인 (운영 버킷 확인은 -rc 배포 때 따로)
class S3FileStorageTest {

    private static final String BUCKET = "test-bucket";
    private static final String KEY = "submissions/11111111-2222-3333-4444-555555555555.pdf";

    private S3Client s3Client;
    private S3Presigner presigner;
    private S3FileStorage storage;

    @BeforeEach
    void setUp() {
        s3Client = mock(S3Client.class);
        presigner = mock(S3Presigner.class);
        storage = new S3FileStorage(BUCKET, s3Client, presigner);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "../escape.pdf", "a/../../escape.pdf", "a/./b.pdf", "/abs.pdf",
        "a\\b.pdf", "a//b.pdf", "a/b/", "a\0b.pdf"})
    void rejectsInvalidKeyOnEveryMethod(String key) {
        assertThatThrownBy(() -> storage.store(key, new ByteArrayInputStream(new byte[0])))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.load(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.temporaryUrl(key, Duration.ofMinutes(5)))
            .isInstanceOf(IllegalArgumentException.class);

        // 잘못된 key면 S3를 부르지 않음
        verifyNoInteractions(s3Client, presigner);
    }

    @Test
    void storeUploadsPdfToBucket() {
        storage.store(KEY, new ByteArrayInputStream("%PDF-test".getBytes(StandardCharsets.UTF_8)));

        ArgumentCaptor<PutObjectRequest> captor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(captor.capture(), any(RequestBody.class));
        assertThat(captor.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(captor.getValue().key()).isEqualTo(KEY);
        assertThat(captor.getValue().contentType()).isEqualTo("application/pdf");
    }

    @Test
    void loadReadsObjectFromBucket() throws Exception {
        byte[] bytes = "%PDF-test".getBytes(StandardCharsets.UTF_8);
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(
            GetObjectResponse.builder().build(), AbortableInputStream.create(new ByteArrayInputStream(bytes))));

        try (InputStream in = storage.load(KEY)) {
            assertThat(in.readAllBytes()).isEqualTo(bytes);
        }

        ArgumentCaptor<GetObjectRequest> captor = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(s3Client).getObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(captor.getValue().key()).isEqualTo(KEY);
    }

    @Test
    void deleteRemovesObjectFromBucket() {
        storage.delete(KEY);

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3Client).deleteObject(captor.capture());
        assertThat(captor.getValue().bucket()).isEqualTo(BUCKET);
        assertThat(captor.getValue().key()).isEqualTo(KEY);
    }

    // 운영자 열람 URL은 호출자가 넘긴 시간(5분)만큼만 유효하게 서명
    @Test
    void temporaryUrlIsSignedForRequestedDuration() throws Exception {
        PresignedGetObjectRequest presigned = mock(PresignedGetObjectRequest.class);
        when(presigned.url()).thenReturn(URI.create("https://test-bucket.s3.example.com/signed").toURL());
        when(presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presigned);

        URI uri = storage.temporaryUrl(KEY, Duration.ofMinutes(5));

        assertThat(uri).hasToString("https://test-bucket.s3.example.com/signed");
        ArgumentCaptor<GetObjectPresignRequest> captor = ArgumentCaptor.forClass(GetObjectPresignRequest.class);
        verify(presigner).presignGetObject(captor.capture());
        assertThat(captor.getValue().signatureDuration()).isEqualTo(Duration.ofMinutes(5));
        assertThat(captor.getValue().getObjectRequest().bucket()).isEqualTo(BUCKET);
        assertThat(captor.getValue().getObjectRequest().key()).isEqualTo(KEY);
    }
}
