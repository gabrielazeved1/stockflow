package com.stockflow.supplier.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Locale;

record AddressRequest(
        @Schema(description = "Logradouro", example = "Rua das Flores") @Size(max = 150) String street,
        @Schema(description = "Número", example = "120") @Size(max = 20) String number,
        @Schema(description = "Complemento", example = "Sala 3") @Size(max = 100) String complement,
        @Schema(description = "Bairro", example = "Centro") @Size(max = 100) String district,
        @Schema(description = "Cidade", example = "Curitiba") @Size(max = 100) String city,
        @Schema(description = "Sigla da UF", example = "PR")
        @Pattern(regexp = "AC|AL|AP|AM|BA|CE|DF|ES|GO|MA|MT|MS|MG|PA|PB|PR|PE|PI|RJ|RN|RS|RO|RR|SC|SP|SE|TO",
                message = "deve ser a sigla de uma UF")
        String state,
        @Schema(description = "CEP com 8 dígitos, com ou sem hífen", example = "80010-000")
        @Pattern(regexp = "\\d{8}", message = "deve ter 8 dígitos, com ou sem hífen antes dos 3 últimos")
        String zipCode) {

    static final AddressRequest EMPTY = new AddressRequest(null, null, null, null, null, null, null);

    // o hífen só é aceito na posição de CEP, senão "1234-5678" viraria um CEP válido
    AddressRequest {
        street = SupplierText.optional(street);
        number = SupplierText.optional(number);
        complement = SupplierText.optional(complement);
        district = SupplierText.optional(district);
        city = SupplierText.optional(city);
        state = state == null || state.isBlank() ? null : state.trim().toUpperCase(Locale.ROOT);
        zipCode = SupplierText.optional(zipCode);
        if (zipCode != null && zipCode.matches("\\d{5}-\\d{3}")) {
            zipCode = zipCode.replace("-", "");
        }
    }
}
