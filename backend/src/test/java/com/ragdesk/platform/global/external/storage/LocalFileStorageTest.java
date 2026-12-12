package com.ragdesk.platform.global.external.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalFileStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void storeLoadDelete() throws Exception {
        LocalFileStorage storage = new LocalFileStorage(tempDir);
        storage.store("submissions/1/file.pdf", new ByteArrayInputStream("%PDF-test".getBytes(StandardCharsets.UTF_8)));

        try (InputStream in = storage.load("submissions/1/file.pdf")) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("%PDF-test");
        }

        storage.delete("submissions/1/file.pdf");
        assertThatThrownBy(() -> storage.load("submissions/1/file.pdf")).isInstanceOf(UncheckedIOException.class);
    }

    // 저장 폴더 밖을 가리키는 key는 거절 (경로 조작 방지)
    @Test
    void rejectsKeyOutsideRoot() {
        LocalFileStorage storage = new LocalFileStorage(tempDir.resolve("root"));

        assertThatThrownBy(() -> storage.store("../escape.pdf", new ByteArrayInputStream(new byte[0])))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.load("a/../../escape.pdf"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    // 빈 값·절대 경로 같은 key도 저장 전에 거절 (S3 구현과 같은 규칙)
    @Test
    void rejectsMalformedKey() {
        LocalFileStorage storage = new LocalFileStorage(tempDir.resolve("root"));

        assertThatThrownBy(() -> storage.load("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.load("/abs.pdf")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete("a//b.pdf")).isInstanceOf(IllegalArgumentException.class);
    }

}
