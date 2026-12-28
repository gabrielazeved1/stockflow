package com.stockflow.supplier.internal;

import io.swagger.v3.oas.annotations.media.Schema;

record SupplierResponse(
        @Schema(description = "Identificador do fornecedor", example = "15") Long id,
        @Schema(description = "Razão social", example = "Distribuidora Boa Safra Ltda") String legalName,
        @Schema(description = "Nome do contato", example = "Carlos Lima") String contactName,
        @Schema(description = "CNPJ, só dígitos", example = "11222333000181") String cnpj,
        @Schema(description = "E-mail de contato", example = "contato@boasafra.example") String email,
        @Schema(description = "Telefone", example = "(41) 3000-0000") String phone,
        @Schema(description = "Endereço") AddressResponse address,
        @Schema(description = "Se o fornecedor pode ser usado em compras", example = "true") boolean active,
        @Schema(description = "Versão do registro, enviada nas edições", example = "0") long version) {

    static SupplierResponse from(Supplier supplier) {
        return new SupplierResponse(supplier.getId(), supplier.getLegalName(), supplier.getContactName(),
                supplier.getCnpj(), supplier.getEmail(), supplier.getPhone(),
                new AddressResponse(supplier.getStreet(), supplier.getNumber(), supplier.getComplement(),
                        supplier.getDistrict(), supplier.getCity(), supplier.getState(), supplier.getZipCode()),
                supplier.isActive(), supplier.getVersion());
    }
}
