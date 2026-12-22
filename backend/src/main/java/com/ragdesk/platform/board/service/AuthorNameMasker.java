package com.ragdesk.platform.board.service;

// 댓글 작성자 이름 가리기 (공지 댓글은 다른 회원에게 보이므로 원본 이름을 내려주지 않음)
// 1글자: *  /  2글자: 첫 글자 + *  /  3글자 이상: 첫 글자 + 가운데 글자 수만큼 * + 마지막 글자 (홍길동 → 홍*동)
// 이모지처럼 두 칸을 차지하는 문자도 한 글자로 센다 (코드포인트 기준)
final class AuthorNameMasker {

    private AuthorNameMasker() {
    }

    // 이름이 없거나 공백뿐이면 null (화면은 역할 라벨을 보여 줌)
    static String mask(String name) {
        if (name == null) {
            return null;
        }
        int[] chars = name.strip().codePoints().toArray();
        if (chars.length == 0) {
            return null;
        }
        if (chars.length == 1) {
            return "*";
        }
        StringBuilder masked = new StringBuilder();
        masked.appendCodePoint(chars[0]);
        if (chars.length == 2) {
            return masked.append('*').toString();
        }
        masked.append("*".repeat(chars.length - 2));
        return masked.appendCodePoint(chars[chars.length - 1]).toString();
    }
}
