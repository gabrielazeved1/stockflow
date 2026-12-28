package com.stockflow.supplier.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SupplierUpdateRequest(
        @Schema(description = "Razão social", example = "Distribuidora Boa Safra Ltda")
        @NotBlank @Size(max = 150) String legalName,
        @Schema(description = "Nome do contato", example = "Carlos Lima") @Size(max = 120) String contactName,
        @Schema(description = "CNPJ válido, com ou sem pontuação. Único entre os fornecedores", example = "11.222.333/0001-81")
        @ValidCnpj String cnpj,
        @Schema(description = "E-mail de contato", example = "contato@boasafra.example") @Email @Size(max = 254) String email,
        @Schema(description = "Telefone", example = "(41) 3000-0000") @Size(max = 30) String phone,
        @Schema(description = "Endereço, todos os campos são opcionais") @Valid AddressRequest address,
        @Schema(description = "Versão lida do fornecedor, para detectar edição concorrente", example = "0")
        @NotNull Long version) {

    SupplierUpdateRequest {
        legalName = legalName == null ? null : legalName.trim();
        contactName = SupplierText.optional(contactName);
        cnpj = SupplierText.cnpj(cnpj);
        email = SupplierText.optional(email);
        phone = SupplierText.optional(phone);
        address = address == null ? AddressRequest.EMPTY : address;
    }

    SupplierRequest fields() {
        return new SupplierRequest(legalName, contactName, cnpj, email, phone, address);
    }
}
