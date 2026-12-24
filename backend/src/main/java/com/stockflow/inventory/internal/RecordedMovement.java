package com.stockflow.inventory.internal;

record RecordedMovement(MovementResponse movement, boolean replayed) {
}
