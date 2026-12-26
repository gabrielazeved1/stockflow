package com.stockflow.supplier.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SupplierUpdateRequest(
        @NotBlank @Size(max = 150) String legalName,
        @Size(max = 120) String contactName,
        @ValidCnpj String cnpj,
        @Email @Size(max = 254) String email,
        @Size(max = 30) String phone,
        @Valid AddressRequest address,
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
