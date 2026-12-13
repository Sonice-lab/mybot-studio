package com.ragdesk.platform.global.external.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

// 로컬·테스트용 파일 저장소. 실행 폴더 아래 local-storage/ 에 저장 (.gitignore 등록됨)
@Component
@Profile({"local", "test"})
public class LocalFileStorage implements FileStorage {

    private final Path root;

    public LocalFileStorage() {
        this(Path.of("local-storage"));
    }

    // 테스트에서 임시 폴더를 넘기기 위한 생성자
    LocalFileStorage(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void store(String key, InputStream content) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("파일 저장 실패", e);
        }
    }

    @Override
    public InputStream load(String key) {
        try {
            return Files.newInputStream(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("파일 읽기 실패", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("파일 삭제 실패", e);
        }
    }

    // shortcut: 로컬에는 만료되는 URL이 없어 파일 경로를 돌려줌, 열람 화면은 배포(S3) 구현에서 확인
    @Override
    public URI temporaryUrl(String key, Duration expiresIn) {
        return resolve(key).toUri();
    }

    // key가 저장 폴더 밖을 가리키면(예: "../secret") 거절
    private Path resolve(String key) {
        Path path = root.resolve(FileStorageKeys.require(key)).normalize();
        if (!path.startsWith(root) || path.equals(root)) {
            throw new IllegalArgumentException("허용되지 않는 파일 key");
        }
        return path;
    }

}
