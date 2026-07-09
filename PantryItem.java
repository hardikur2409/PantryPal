package com.pantrypal.model;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A physical item sitting in the pantry right now: a Product plus the
 * bookkeeping (when it was added, when it's expected to go bad, how many
 * units) needed to compute a live PantryStatus.
 */
public record PantryItem(
        String id,
        Product product,
        int quantity,
        LocalDate addedOn,
        LocalDate estimatedExpiry
) {
    public static PantryItem newlyAdded(Product product, int quantity) {
        LocalDate today = LocalDate.now();
        return new PantryItem(
                UUID.randomUUID().toString(),
                product,
                quantity,
                today,
                today.plusDays(product.shelfLifeDays())
        );
    }

    public PantryStatus currentStatus() {
        long daysRemaining = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), estimatedExpiry);
        return PantryStatus.fromDaysRemaining(daysRemaining);
    }
}
