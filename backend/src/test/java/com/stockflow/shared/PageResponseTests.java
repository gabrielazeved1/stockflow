package com.stockflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class PageResponseTests {

    @Test
    void shouldRoundTotalPagesUp() {
        var page = PageResponse.of(List.of("a"), 2, 20, 41);

        assertThat(page.totalPages()).isEqualTo(3);
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.totalElements()).isEqualTo(41);
    }

    @Test
    void shouldReportZeroPagesWhenEmpty() {
        var page = PageResponse.of(List.of(), 0, 20, 0);

        assertThat(page.totalPages()).isZero();
        assertThat(page.content()).isEmpty();
    }
}
