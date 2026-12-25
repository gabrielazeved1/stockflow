package com.stockflow.catalog;

// implementada fora do catalog para que ele consulte o saldo sem depender do inventory (research R2)
public interface ProductDeactivationGuard {

    void checkCanDeactivate(long productId);
}
