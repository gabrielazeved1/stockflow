package com.stockflow.supplier.internal;

record SupplierResponse(Long id, String legalName, String contactName, String cnpj, String email, String phone,
        AddressResponse address, boolean active, long version) {

    static SupplierResponse from(Supplier supplier) {
        return new SupplierResponse(supplier.getId(), supplier.getLegalName(), supplier.getContactName(),
                supplier.getCnpj(), supplier.getEmail(), supplier.getPhone(),
                new AddressResponse(supplier.getStreet(), supplier.getNumber(), supplier.getComplement(),
                        supplier.getDistrict(), supplier.getCity(), supplier.getState(), supplier.getZipCode()),
                supplier.isActive(), supplier.getVersion());
    }
}
