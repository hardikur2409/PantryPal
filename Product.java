package com.pantrypal.model;

/**
 * Immutable description of a grocery product, typically resolved from a
 * barcode lookup (e.g. Open Food Facts) or entered manually by the user.
 *
 * Using a record here (rather than a classic POJO) gives us free equals/
 * hashCode/toString and makes the data model read like documentation.
 */
public record Product(
        String barcode,
        String name,
        String category,
        int shelfLifeDays // typical shelf life once opened/purchased, used to estimate expiry
) {
    public Product {
        if (barcode == null || barcode.isBlank()) {
            throw new IllegalArgumentException("barcode must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (shelfLifeDays < 0) {
            throw new IllegalArgumentException("shelfLifeDays must not be negative");
        }
    }
}
