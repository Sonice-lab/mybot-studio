package com.ragdesk.platform.global.external.storage;

// 저장소 key 검사. 로컬·S3 구현이 같은 규칙을 쓰도록 한곳에 둔다.
// key는 서버가 만든 값("submissions/<UUID>.pdf")만 허용하고, 경로를 건드리는 모양은 거절한다.
final class FileStorageKeys {

    private static final String REJECTED = "허용되지 않는 파일 key";

    private FileStorageKeys() {
    }

    // 문제가 없으면 key를 그대로 돌려주고, 아니면 IllegalArgumentException (key 값은 메시지에 넣지 않음)
    static String require(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException(REJECTED);
        }
        if (key.startsWith("/") || key.indexOf('\\') >= 0 || key.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(REJECTED);
        }
        // 빈 구간("a//b", 끝의 "/")과 "."·".." 구간 거절
        for (String segment : key.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException(REJECTED);
            }
        }
        return key;
    }
}
