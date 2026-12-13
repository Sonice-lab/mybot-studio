package com.ragdesk.platform.global.external.storage;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

// 운영 환경에서 제출 PDF를 비공개 S3 버킷에 저장한다.
// 버킷과 리전은 환경변수에서 읽고, AWS 인증에는 EC2 IAM 역할을 사용한다.
@Component
@Profile("prod")
public class S3FileStorage implements FileStorage {

    private static final Logger log = LoggerFactory.getLogger(S3FileStorage.class);

    private final String bucket;
    private final S3Client s3Client;
    private final S3Presigner presigner;

    @Autowired
    public S3FileStorage(
        @Value("${AWS_REGION:}") String regionName,
        @Value("${S3_BUCKET:}") String bucket
    ) {
        Assert.hasText(regionName, "AWS_REGION을 설정해 주세요.");
        Assert.hasText(bucket, "S3_BUCKET을 설정해 주세요.");

        Region region = Region.of(regionName);
        this.bucket = bucket;
        this.s3Client = S3Client.builder().region(region).build();

        try {
            this.presigner = S3Presigner.builder().region(region).build();
        } catch (RuntimeException exception) {
            s3Client.close();
            throw exception;
        }
    }

    // 테스트에서 가짜 S3 클라이언트를 넣기 위한 생성자
    S3FileStorage(String bucket, S3Client s3Client, S3Presigner presigner) {
        this.bucket = bucket;
        this.s3Client = s3Client;
        this.presigner = presigner;
    }

    @Override
    public void store(String key, InputStream content) {
        FileStorageKeys.require(key);
        Path temporaryFile = null;

        try {
            // SDK가 업로드를 재시도해도 같은 바이트를 다시 읽을 수 있도록
            // 입력 스트림을 임시 파일로 복사한다. 입력 스트림은 호출자가 닫는다.
            temporaryFile = Files.createTempFile("s3-submission-", ".pdf");
            Files.copy(content, temporaryFile, StandardCopyOption.REPLACE_EXISTING);

            PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType("application/pdf")
                .build();
            s3Client.putObject(request, RequestBody.fromFile(temporaryFile));
        } catch (IOException exception) {
            throw new UncheckedIOException("S3 업로드용 임시 파일 처리에 실패했습니다.", exception);
        } finally {
            deleteTemporaryFile(temporaryFile);
        }
    }

    // 반환된 S3 응답 스트림은 호출자가 사용 후 닫는다.
    @Override
    public InputStream load(String key) {
        return s3Client.getObject(getObjectRequest(key));
    }

    @Override
    public void delete(String key) {
        FileStorageKeys.require(key);
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
    }

    // 호출자가 제출본 열람 권한을 확인한 뒤 호출한다.
    // 발급된 URL은 만료 전까지 다운로드 권한을 부여하므로 로그에 남기지 않는다.
    @Override
    public URI temporaryUrl(String key, Duration expiresIn) {
        GetObjectPresignRequest request = GetObjectPresignRequest.builder()
            .signatureDuration(expiresIn)
            .getObjectRequest(getObjectRequest(key))
            .build();
        return URI.create(presigner.presignGetObject(request).url().toExternalForm());
    }

    private GetObjectRequest getObjectRequest(String key) {
        FileStorageKeys.require(key);
        return GetObjectRequest.builder()
            .bucket(bucket)
            .key(key)
            .build();
    }

    private void deleteTemporaryFile(Path file) {
        if (file == null) {
            return;
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException exception) {
            log.warn("S3 업로드용 임시 파일 삭제에 실패했습니다.", exception);
        }
    }

    @PreDestroy
    void close() {
        try {
            presigner.close();
        } finally {
            s3Client.close();
        }
    }
}
