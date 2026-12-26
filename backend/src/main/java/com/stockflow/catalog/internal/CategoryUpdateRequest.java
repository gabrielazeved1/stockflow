package com.stockflow.catalog.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CategoryUpdateRequest(@NotBlank @Size(max = 120) String name, Long parentId, @NotNull Long version) {

    CategoryUpdateRequest {
        name = name == null ? null : name.trim();
    }
}
