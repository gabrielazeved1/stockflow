package com.stockflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LikePatternsTests {

    @Test
    void shouldEscapeWildcardsAndBackslash() {
        assertThat(LikePatterns.escape("50%_\\x")).isEqualTo("50\\%\\_\\\\x");
    }

    @Test
    void shouldKeepTextWithoutWildcards() {
        assertThat(LikePatterns.escape("café torrado")).isEqualTo("café torrado");
    }
}
