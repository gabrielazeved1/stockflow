package com.stockflow.identity.internal;

import jakarta.validation.constraints.NotNull;

record UserStatusRequest(@NotNull Boolean active) {
}
