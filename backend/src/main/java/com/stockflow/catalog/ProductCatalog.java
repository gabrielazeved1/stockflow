package com.stockflow.catalog;

public interface ProductCatalog {

    // for share bloqueia a desativação concorrente até o fim da transação do chamador (research R2)
    ProductSnapshot lockForMovement(long id);
}
