package com.stockflow.supplier.internal;

import jakarta.validation.constraints.NotNull;

record StatusRequest(@NotNull Boolean active) {
}
