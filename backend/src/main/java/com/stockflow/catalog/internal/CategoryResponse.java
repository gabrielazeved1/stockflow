package com.stockflow.catalog.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

record CategoryResponse(
        @Schema(description = "Identificador da categoria", example = "3") Long id,
        @Schema(description = "Nome da categoria", example = "Mercearia") String name,
        @Schema(description = "Categoria pai, ausente numa categoria raiz", example = "1") Long parentId,
        @Schema(description = "Se a categoria aceita novos produtos", example = "true") boolean active,
        @Schema(description = "Versão do registro, enviada nas edições", example = "0") long version,
        @Schema(description = "Subcategorias, preenchidas só na árvore das categorias raiz") List<CategoryResponse> children) {

    static CategoryResponse from(Category category) {
        return from(category, List.of());
    }

    static CategoryResponse from(Category category, List<CategoryResponse> children) {
        return new CategoryResponse(category.getId(), category.getName(), category.getParentId(),
                category.isActive(), category.getVersion(), children);
    }
}
