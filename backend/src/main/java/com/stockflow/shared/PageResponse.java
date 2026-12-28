package com.stockflow.shared;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record PageResponse<T>(
        @Schema(description = "Itens da página") List<T> content,
        @Schema(description = "Número da página, a partir de 0", example = "0") int page,
        @Schema(description = "Tamanho da página (padrão 20, máximo 100)", example = "20") int size,
        @Schema(description = "Total de itens em todas as páginas", example = "135") long totalElements,
        @Schema(description = "Total de páginas", example = "7") int totalPages) {

    public static <T> PageResponse<T> of(List<T> content, int page, int size, long totalElements) {
        var totalPages = (int) ((totalElements + size - 1) / size);
        return new PageResponse<>(List.copyOf(content), page, size, totalElements, totalPages);
    }
}
