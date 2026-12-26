package com.stockflow.identity.internal;

import jakarta.validation.constraints.NotBlank;

record ChangePasswordRequest(@NotBlank String currentPassword, @ValidPassword String newPassword) {
}
