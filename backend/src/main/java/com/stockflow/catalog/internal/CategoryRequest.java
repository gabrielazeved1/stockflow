package com.stockflow.catalog.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CategoryRequest(@NotBlank @Size(max = 120) String name, Long parentId) {

    // espaços nas pontas são ignorados, então precisam sair antes da validação
    CategoryRequest {
        name = name == null ? null : name.trim();
    }
}
