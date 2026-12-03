package com.ragdesk.platform.global.external.storage;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;

// 파일(PDF) 저장소 약속. 로컬·CI는 LocalFileStorage(디스크 폴더), 배포는 S3 구현 (docs/tech-stack.md 5.7)
// key는 서버가 만든 값만 씁니다. 사용자가 올린 파일 이름을 key로 쓰지 않음 (경로 조작 방지, docs/security-policy.md 8장)
// 파일 메타데이터(원래 이름, 크기, 소유 관계)는 DB에 따로 저장하고, 권한 확인은 호출하는 쪽이 먼저 함
public interface FileStorage {

    void store(String key, InputStream content);

    // 없는 key면 예외
    InputStream load(String key);

    void delete(String key);

    // 운영자 자료 열람용 단기 URL (초기 5분). 권한 확인 뒤에만 발급하고 로그에 남기지 않음
    URI temporaryUrl(String key, Duration expiresIn);

}
