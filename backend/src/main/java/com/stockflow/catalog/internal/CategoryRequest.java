package com.stockflow.catalog.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CategoryRequest(
        @Schema(description = "Nome da categoria, único entre as de mesmo pai", example = "Mercearia")
        @NotBlank @Size(max = 120) String name,
        @Schema(description = "Categoria pai, ausente numa categoria raiz. A árvore tem no máximo dois níveis", example = "1")
        Long parentId) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    CategoryRequest {
        name = name == null ? null : name.trim();
    }
}
