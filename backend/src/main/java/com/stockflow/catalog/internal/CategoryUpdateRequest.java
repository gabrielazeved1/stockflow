package com.stockflow.catalog.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CategoryUpdateRequest(
        @Schema(description = "Nome da categoria, único entre as de mesmo pai", example = "Mercearia")
        @NotBlank @Size(max = 120) String name,
        @Schema(description = "Categoria pai, ausente numa categoria raiz", example = "1") Long parentId,
        @Schema(description = "Versão lida da categoria, para detectar edição concorrente", example = "0")
        @NotNull Long version) {

    CategoryUpdateRequest {
        name = name == null ? null : name.trim();
    }
}
