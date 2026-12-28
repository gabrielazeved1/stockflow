package com.stockflow.catalog.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

record ChangeStatusRequest(
        @Schema(description = "Verdadeiro para ativar e falso para desativar", example = "false")
        @NotNull Boolean active) {
}
