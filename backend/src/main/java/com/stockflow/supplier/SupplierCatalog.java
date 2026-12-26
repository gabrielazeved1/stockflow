package com.stockflow.supplier;

public interface SupplierCatalog {

    // for share bloqueia a desativação concorrente até o fim da transação do chamador (research R6)
    SupplierSnapshot lockForMovement(long id);
}
