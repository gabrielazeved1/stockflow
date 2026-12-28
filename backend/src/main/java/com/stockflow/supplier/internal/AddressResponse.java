package com.stockflow.supplier.internal;

import io.swagger.v3.oas.annotations.media.Schema;

record AddressResponse(
        @Schema(description = "Logradouro", example = "Rua das Flores") String street,
        @Schema(description = "Número", example = "120") String number,
        @Schema(description = "Complemento", example = "Sala 3") String complement,
        @Schema(description = "Bairro", example = "Centro") String district,
        @Schema(description = "Cidade", example = "Curitiba") String city,
        @Schema(description = "Sigla da UF", example = "PR") String state,
        @Schema(description = "CEP, só dígitos", example = "80010000") String zipCode) {
}
