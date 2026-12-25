package com.stockflow.catalog.internal;

import jakarta.validation.constraints.NotNull;

record ChangeStatusRequest(@NotNull Boolean active) {
}
