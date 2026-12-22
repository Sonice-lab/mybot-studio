package com.ragdesk.platform.board.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

// 작성자 이름 가리기 규칙 (DB 없이)
class AuthorNameMaskerTest {

    @Test
    void oneCharacterIsFullyMasked() {
        assertThat(AuthorNameMasker.mask("김")).isEqualTo("*");
    }

    @Test
    void twoCharactersKeepOnlyTheFirst() {
        assertThat(AuthorNameMasker.mask("김철")).isEqualTo("김*");
    }

    @Test
    void threeOrMoreKeepFirstAndLast() {
        assertThat(AuthorNameMasker.mask("홍길동")).isEqualTo("홍*동");
        assertThat(AuthorNameMasker.mask("남궁민수")).isEqualTo("남**수");
        assertThat(AuthorNameMasker.mask("부가나다라단")).isEqualTo("부****단");
        assertThat(AuthorNameMasker.mask("John Smith")).isEqualTo("J********h");
    }

    @Test
    void surroundingSpacesAreIgnored() {
        assertThat(AuthorNameMasker.mask("  홍길동 ")).isEqualTo("홍*동");
    }

    @Test
    void emojiCountsAsOneCharacter() {
        assertThat(AuthorNameMasker.mask("가😀나")).isEqualTo("가*나");
    }

    @Test
    void missingOrBlankNameIsNull() {
        assertThat(AuthorNameMasker.mask(null)).isNull();
        assertThat(AuthorNameMasker.mask("")).isNull();
        assertThat(AuthorNameMasker.mask("   ")).isNull();
    }
}
